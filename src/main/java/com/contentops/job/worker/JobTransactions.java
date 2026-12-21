package com.contentops.job.worker;

import com.contentops.common.audit.AuditLogger;
import com.contentops.content.config.ContentCacheConfig;
import com.contentops.content.domain.Content;
import com.contentops.content.domain.ContentRepository;
import com.contentops.content.domain.ContentStatus;
import com.contentops.job.domain.GenerationJob;
import com.contentops.job.domain.GenerationJobRepository;
import com.contentops.job.domain.JobStatus;
import com.contentops.job.llm.CostCalculator;
import com.contentops.job.llm.LlmResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 워커의 DB 단계 3개. 각각 짧은 트랜잭션이고, LLM 호출은 이 클래스 밖(JobProcessor)에서 한다.
 * ① claim: job 을 잠그고 RUNNING 으로 → 커밋(잠금 해제)
 * ② (트랜잭션 밖) LLM 호출 — 수 초~수십 초 걸리는 외부 HTTP 동안 DB 커넥션과 행 잠금을 쥐고 있지 않는다.
 * ③ complete / fail: 새 트랜잭션으로 결과·계측 저장 + 콘텐츠 상태 전이 + 감사 로그
 * ②가 리스(app.worker.lease-seconds)보다 오래 걸리면 다른 워커가 회수할 수 있어, ③은 펜싱(attempts 비교)을 먼저 한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JobTransactions {

    private final GenerationJobRepository jobRepository;
    private final ContentRepository contentRepository;
    private final CostCalculator costCalculator;
    private final AuditLogger auditLogger;
    private final CacheManager cacheManager;
    private final WorkerProperties workerProperties;

    /**
     * 집을 수 있는 job 을 잠그고 RUNNING 으로. 리스가 지난 RUNNING(죽은 워커의 job)은 여기서 회수만 하고 실행하지 않는다 —
     * 회수는 실패 1회로 세어 RETRYING(백오프 뒤 다시 집힘) 또는 FAILED(횟수 소진, 콘텐츠도 FAILED)가 된다.
     */
    @Transactional
    public List<ClaimedJob> claim(int limit) {
        Instant now = Instant.now();
        Instant leaseUntil = now.plusSeconds(workerProperties.leaseSeconds());
        List<ClaimedJob> claimed = new ArrayList<>();
        for (GenerationJob job : jobRepository.findClaimableForUpdate(limit)) {
            if (job.getStatus() == JobStatus.RUNNING) {
                recoverExpired(job, now);
                continue;
            }
            Content content = contentRepository.findById(job.getContentId()).orElseThrow();
            String prompt = PromptBuilder.build(content.getTitle(), content.getBody());
            job.markRunning(prompt, leaseUntil);
            claimed.add(new ClaimedJob(job.getId(), job.getContentId(), prompt, job.getAttempts()));
        }
        return claimed;
    }

    private void recoverExpired(GenerationJob job, Instant now) {
        job.expireLease(now);
        log.warn("job lease expired jobId={} attempts={} final={}", job.getId(), job.getAttempts(), job.isFailed());
        if (job.isFailed()) {
            Content content = contentRepository.findById(job.getContentId()).orElseThrow();
            transition(content, ContentStatus.FAILED, job.getId());
        }
    }

    /**
     * 성공: job 결과·토큰·비용·지연 저장, 콘텐츠 GENERATING → REVIEW_REQUESTED.
     * @return 저장한 비용. 내 클레임이 이미 회수됐으면(펜싱 실패) empty — 결과를 버린다.
     */
    @Transactional
    public Optional<BigDecimal> complete(ClaimedJob claim, LlmResult result, int latencyMs) {
        GenerationJob job = jobRepository.findById(claim.jobId()).orElseThrow();
        if (!job.isHeldBy(claim.attempts())) {
            return Optional.empty();
        }
        BigDecimal cost = costCalculator.costUsd(result.promptTokens(), result.completionTokens());
        job.recordSuccess(result.text(), result.promptTokens(), result.completionTokens(), cost, latencyMs);

        Content content = contentRepository.findById(job.getContentId()).orElseThrow();
        content.applyGeneratedBody(result.text());
        transition(content, ContentStatus.REVIEW_REQUESTED, job.getId());
        return Optional.of(cost);
    }

    /**
     * 실패: 재시도가 남았으면 job 만 RETRYING(콘텐츠는 GENERATING 유지 — 재시도는 job 의 책임),
     * 다 썼거나 재시도 불가면 job FAILED + 콘텐츠 FAILED.
     * @return 최종 실패(FAILED)면 true. 내 클레임이 이미 회수됐으면 아무것도 바꾸지 않고 false.
     */
    @Transactional
    public boolean fail(ClaimedJob claim, String errorCode, boolean retryable) {
        GenerationJob job = jobRepository.findById(claim.jobId()).orElseThrow();
        if (!job.isHeldBy(claim.attempts())) {
            log.warn("stale claim ignored jobId={} claimedAttempts={}", claim.jobId(), claim.attempts());
            return false;
        }
        job.recordFailure(errorCode, retryable, Instant.now());
        if (job.isFailed()) {
            Content content = contentRepository.findById(job.getContentId()).orElseThrow();
            transition(content, ContentStatus.FAILED, job.getId());
        }
        return job.isFailed();
    }

    private void transition(Content content, ContentStatus next, Long jobId) {
        ContentStatus from = content.changeStatus(next);
        // actor null = 시스템(워커). 사람이 한 전이와 구분된다.
        auditLogger.record(null, AuditLogger.ACTION_STATUS_CHANGED, AuditLogger.TARGET_CONTENT, content.getId(),
                Map.of("from", from.name(), "to", next.name(), "jobId", jobId));
        // 트랜잭션 인지 캐시라 실제 삭제는 커밋 뒤에 일어난다(ContentCacheConfig).
        Cache cache = cacheManager.getCache(ContentCacheConfig.CONTENT_DETAIL);
        if (cache != null) {
            cache.evict(content.getId());
        }
    }
}
