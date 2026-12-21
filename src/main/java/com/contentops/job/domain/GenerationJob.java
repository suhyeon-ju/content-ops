package com.contentops.job.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * LLM 생성 작업 한 건. (content_id, idempotency_key) 유니크가 중복 생성의 최종 방어선이다(V2).
 */
@Entity
@Table(name = "generation_job")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GenerationJob {

    public static final String ERROR_LEASE_EXPIRED = "LEASE_EXPIRED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "content_id", nullable = false, updatable = false)
    private Long contentId;

    @Column(name = "idempotency_key", nullable = false, length = 100, updatable = false)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private JobStatus status;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts;

    // 아래 계측 필드는 Day 4 워커가 채운다.
    @Column(columnDefinition = "text")
    private String prompt;

    @Column(columnDefinition = "text")
    private String output;

    @Column(name = "prompt_tokens")
    private Integer promptTokens;

    @Column(name = "completion_tokens")
    private Integer completionTokens;

    @Column(name = "cost_usd", precision = 12, scale = 6)
    private BigDecimal costUsd;

    @Column(name = "latency_ms")
    private Integer latencyMs;

    @Column(name = "error_code", length = 50)
    private String errorCode;

    @Column(name = "next_retry_at", nullable = false)
    private Instant nextRetryAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    private GenerationJob(Long contentId, String idempotencyKey) {
        this.contentId = Objects.requireNonNull(contentId);
        this.idempotencyKey = Objects.requireNonNull(idempotencyKey);
        this.status = JobStatus.QUEUED;
        this.attempts = 0;
        this.maxAttempts = 3;
        // JPA 는 INSERT 에 이 컬럼을 항상 넣으므로(null 포함) DB 기본값 now() 가 적용되지 않는다.
        // 값을 직접 넣어야 "즉시 클레임 대상"이 된다. DB 기본값은 JPA 밖에서 넣는 경우의 안전망이다.
        this.nextRetryAt = Instant.now();
    }

    public static GenerationJob queue(Long contentId, String idempotencyKey) {
        return new GenerationJob(contentId, idempotencyKey);
    }

    /**
     * 워커가 집었다. 클레임 트랜잭션이 커밋되면 status 가 RUNNING 이라 다른 워커의 클레임 조건에서 빠진다.
     * 프롬프트는 이 시점의 스냅샷으로 남긴다 — 나중에 비용·결과를 "어떤 입력으로" 냈는지 재현할 수 있게.
     * RUNNING 동안 next_retry_at 은 "리스 만료 시각"이다. 워커가 죽어 결과를 못 남기면 이 시각 뒤에 회수된다.
     * 새 컬럼 대신 이 컬럼을 쓴 이유: 회수 조회도 기존 인덱스 (status, next_retry_at) 하나로 끝난다.
     */
    public void markRunning(String prompt, Instant leaseUntil) {
        if (status != JobStatus.QUEUED && status != JobStatus.RETRYING) {
            throw new IllegalStateException("job " + id + " 은 " + status + " 상태라 클레임할 수 없습니다.");
        }
        this.status = JobStatus.RUNNING;
        this.prompt = prompt;
        this.nextRetryAt = Objects.requireNonNull(leaseUntil);
    }

    /**
     * 리스가 지난 RUNNING job 회수. 이전 워커의 시도를 실패 1회로 센다(LEASE_EXPIRED, 재시도 가능).
     * 횟수로 세는 이유: 매번 워커를 죽이는 job(예: 메모리 폭주)이 무한히 다시 집히지 않게 max_attempts 가 끊는다.
     */
    public void expireLease(Instant now) {
        recordFailure(ERROR_LEASE_EXPIRED, true, now);
    }

    /**
     * 펜싱: 클레임 당시의 attempts 와 지금이 같고 여전히 RUNNING 이어야 결과를 쓸 수 있다.
     * 느린(죽지 않은) 워커가 리스 만료 뒤에 돌아오면 회수 때 attempts 가 이미 올라가 있어 false — 결과를 버린다.
     */
    public boolean isHeldBy(int claimedAttempts) {
        return status == JobStatus.RUNNING && attempts == claimedAttempts;
    }

    public void recordSuccess(String output, int promptTokens, int completionTokens, BigDecimal costUsd, int latencyMs) {
        requireRunning();
        this.attempts++;
        this.status = JobStatus.SUCCEEDED;
        this.output = output;
        this.promptTokens = promptTokens;
        this.completionTokens = completionTokens;
        this.costUsd = costUsd;
        this.latencyMs = latencyMs;
        this.errorCode = null;
    }

    /**
     * 실패 기록. 재시도할 수 있고 횟수가 남았으면 RETRYING + 지수 백오프(2초, 4초), 아니면 FAILED.
     * 바로 다시 부르지 않고 간격을 벌리는 이유: 429·일시 장애는 곧바로 재호출하면 같은 이유로 또 실패한다.
     */
    public void recordFailure(String errorCode, boolean retryable, Instant now) {
        requireRunning();
        this.attempts++;
        this.errorCode = errorCode;
        if (retryable && attempts < maxAttempts) {
            this.status = JobStatus.RETRYING;
            this.nextRetryAt = now.plusSeconds(backoffSeconds(attempts));
        } else {
            this.status = JobStatus.FAILED;
        }
    }

    /** attempts 회 실패한 뒤의 대기 시간: 2^attempts 초 (1회 → 2초, 2회 → 4초). */
    static long backoffSeconds(int attempts) {
        return 1L << attempts;
    }

    public boolean isFailed() {
        return status == JobStatus.FAILED;
    }

    private void requireRunning() {
        if (status != JobStatus.RUNNING) {
            throw new IllegalStateException("job " + id + " 은 RUNNING 이 아니라 " + status + " 입니다.");
        }
    }
}
