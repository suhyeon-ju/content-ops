package com.contentops.job.worker;

import com.contentops.job.llm.LlmClient;
import com.contentops.job.llm.LlmException;
import com.contentops.job.llm.LlmResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * 폴링 1회 = 클레임 → job 마다 (LLM 호출 → 결과 저장). 이 클래스에는 @Transactional 을 두지 않는다.
 * 스케줄러(JobPoller, worker 프로파일)와 분리해서, 테스트가 타이머 없이 pollOnce() 를 직접 부를 수 있게 했다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@EnableConfigurationProperties(WorkerProperties.class)
public class JobProcessor {

    private final JobTransactions transactions;
    private final LlmClient llmClient;
    private final WorkerProperties properties;

    /** @return 이번에 집은 job 수 */
    public int pollOnce() {
        List<ClaimedJob> claimed = transactions.claim(properties.batchSize());
        claimed.forEach(this::process);
        return claimed.size();
    }

    private void process(ClaimedJob job) {
        long start = System.nanoTime();
        try {
            LlmResult result = llmClient.generate(job.prompt());
            int latencyMs = (int) ((System.nanoTime() - start) / 1_000_000);
            Optional<BigDecimal> cost = transactions.complete(job, result, latencyMs);
            if (cost.isEmpty()) {
                // 리스가 지나 다른 워커가 회수한 job. 결과를 버린다 — 이 호출의 LLM 비용은 job 에 남지 않는다.
                log.warn("stale claim result discarded jobId={} claimedAttempts={} latencyMs={}",
                        job.jobId(), job.attempts(), latencyMs);
                return;
            }
            // 프롬프트·결과 원문은 로그에 남기지 않는다(CLAUDE.md 7장). 계측값만.
            log.info("job succeeded jobId={} latencyMs={} promptTokens={} completionTokens={} costUsd={}",
                    job.jobId(), latencyMs, result.promptTokens(), result.completionTokens(), cost.get());
        } catch (LlmException e) {
            boolean finalFailure = transactions.fail(job, e.errorCode(), e.retryable());
            log.warn("job failed jobId={} errorCode={} retryable={} final={}",
                    job.jobId(), e.errorCode(), e.retryable(), finalFailure);
        } catch (RuntimeException e) {
            // 예상 못 한 오류(파싱·DB 등). 원인을 모르니 비용이 드는 재시도는 하지 않고 바로 실패시킨다.
            log.error("job unexpected error jobId={}", job.jobId(), e);
            try {
                transactions.fail(job, "INTERNAL_ERROR", false);
            } catch (RuntimeException inner) {
                // 실패 기록조차 안 되면 job 은 RUNNING 으로 남지만, 리스가 지나면 다음 클레임이 회수한다.
                log.error("job could not be marked failed jobId={}", job.jobId(), inner);
            }
        }
    }
}
