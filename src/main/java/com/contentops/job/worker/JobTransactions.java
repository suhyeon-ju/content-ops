package com.contentops.job.worker;

import com.contentops.common.audit.AuditLogger;
import com.contentops.content.config.ContentCacheConfig;
import com.contentops.content.domain.Content;
import com.contentops.content.domain.ContentRepository;
import com.contentops.content.domain.ContentStatus;
import com.contentops.job.domain.GenerationJob;
import com.contentops.job.domain.GenerationJobRepository;
import com.contentops.job.llm.CostCalculator;
import com.contentops.job.llm.LlmResult;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 워커의 DB 단계 3개. 각각 짧은 트랜잭션이고, LLM 호출은 이 클래스 밖(JobProcessor)에서 한다.
 * ① claim: job 을 잠그고 RUNNING 으로 → 커밋(잠금 해제)
 * ② (트랜잭션 밖) LLM 호출 — 수 초~수십 초 걸리는 외부 HTTP 동안 DB 커넥션과 행 잠금을 쥐고 있지 않는다.
 * ③ complete / fail: 새 트랜잭션으로 결과·계측 저장 + 콘텐츠 상태 전이 + 감사 로그
 */
@Component
@RequiredArgsConstructor
public class JobTransactions {

    private final GenerationJobRepository jobRepository;
    private final ContentRepository contentRepository;
    private final CostCalculator costCalculator;
    private final AuditLogger auditLogger;
    private final CacheManager cacheManager;

    @Transactional
    public List<ClaimedJob> claim(int limit) {
        List<GenerationJob> jobs = jobRepository.findClaimableForUpdate(limit);
        return jobs.stream().map(job -> {
            Content content = contentRepository.findById(job.getContentId()).orElseThrow();
            String prompt = PromptBuilder.build(content.getTitle(), content.getBody());
            job.markRunning(prompt);
            return new ClaimedJob(job.getId(), job.getContentId(), prompt);
        }).toList();
    }

    /** 성공: job 결과·토큰·비용·지연 저장, 콘텐츠 GENERATING → REVIEW_REQUESTED. */
    @Transactional
    public BigDecimal complete(Long jobId, LlmResult result, int latencyMs) {
        GenerationJob job = jobRepository.findById(jobId).orElseThrow();
        BigDecimal cost = costCalculator.costUsd(result.promptTokens(), result.completionTokens());
        job.recordSuccess(result.text(), result.promptTokens(), result.completionTokens(), cost, latencyMs);

        Content content = contentRepository.findById(job.getContentId()).orElseThrow();
        content.applyGeneratedBody(result.text());
        transition(content, ContentStatus.REVIEW_REQUESTED, jobId);
        return cost;
    }

    /**
     * 실패: 재시도가 남았으면 job 만 RETRYING(콘텐츠는 GENERATING 유지 — 재시도는 job 의 책임),
     * 다 썼거나 재시도 불가면 job FAILED + 콘텐츠 FAILED.
     * @return 최종 실패(FAILED)면 true
     */
    @Transactional
    public boolean fail(Long jobId, String errorCode, boolean retryable) {
        GenerationJob job = jobRepository.findById(jobId).orElseThrow();
        job.recordFailure(errorCode, retryable, Instant.now());
        if (job.isFailed()) {
            Content content = contentRepository.findById(job.getContentId()).orElseThrow();
            transition(content, ContentStatus.FAILED, jobId);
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
