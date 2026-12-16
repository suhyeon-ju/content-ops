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
}
