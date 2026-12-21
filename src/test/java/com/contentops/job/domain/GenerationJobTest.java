package com.contentops.job.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("GenerationJob 재시도·상태 규칙 (DB 없음)")
class GenerationJobTest {

    private static final Instant NOW = Instant.parse("2026-12-16T00:00:00Z");

    @Test
    @DisplayName("백오프는 2^attempts 초: 1회 실패 2초, 2회 실패 4초")
    void 백오프_계산() {
        assertThat(GenerationJob.backoffSeconds(1)).isEqualTo(2);
        assertThat(GenerationJob.backoffSeconds(2)).isEqualTo(4);
    }

    @Test
    @DisplayName("재시도 가능한 실패 3번: RETRYING(+2초) → RETRYING(+4초) → FAILED")
    void 재시도_후_최종_실패() {
        GenerationJob job = GenerationJob.queue(1L, "k");

        job.markRunning("p", NOW);
        job.recordFailure("LLM_TIMEOUT", true, NOW);
        assertThat(job.getStatus()).isEqualTo(JobStatus.RETRYING);
        assertThat(job.getAttempts()).isEqualTo(1);
        assertThat(job.getNextRetryAt()).isEqualTo(NOW.plusSeconds(2));

        job.markRunning("p", NOW);
        job.recordFailure("LLM_TIMEOUT", true, NOW);
        assertThat(job.getStatus()).isEqualTo(JobStatus.RETRYING);
        assertThat(job.getNextRetryAt()).isEqualTo(NOW.plusSeconds(4));

        job.markRunning("p", NOW);
        job.recordFailure("LLM_TIMEOUT", true, NOW);
        assertThat(job.getStatus()).isEqualTo(JobStatus.FAILED);
        assertThat(job.getAttempts()).isEqualTo(3);
        assertThat(job.getErrorCode()).isEqualTo("LLM_TIMEOUT");
    }

    @Test
    @DisplayName("재시도 불가능한 실패는 첫 번째에 바로 FAILED")
    void 재시도_불가_즉시_실패() {
        GenerationJob job = GenerationJob.queue(1L, "k");
        job.markRunning("p", NOW);

        job.recordFailure("LLM_CLIENT_ERROR_400", false, NOW);

        assertThat(job.isFailed()).isTrue();
        assertThat(job.getAttempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("성공하면 결과·토큰·비용·지연이 남고 에러 코드는 지워진다")
    void 성공_기록() {
        GenerationJob job = GenerationJob.queue(1L, "k");
        job.markRunning("p", NOW);
        job.recordFailure("LLM_TIMEOUT", true, NOW);
        job.markRunning("p", NOW);

        job.recordSuccess("out", 10, 20, new BigDecimal("0.000123"), 150);

        assertThat(job.getStatus()).isEqualTo(JobStatus.SUCCEEDED);
        assertThat(job.getAttempts()).isEqualTo(2);
        assertThat(job.getPromptTokens()).isEqualTo(10);
        assertThat(job.getCompletionTokens()).isEqualTo(20);
        assertThat(job.getCostUsd()).isEqualByComparingTo("0.000123");
        assertThat(job.getLatencyMs()).isEqualTo(150);
        assertThat(job.getErrorCode()).isNull();
    }

    @Test
    @DisplayName("RUNNING 이 아닌 job 에 결과를 기록하거나, 끝난 job 을 다시 클레임하면 예외")
    void 잘못된_job_상태() {
        GenerationJob job = GenerationJob.queue(1L, "k");
        assertThatThrownBy(() -> job.recordSuccess("o", 1, 1, BigDecimal.ZERO, 1))
                .isInstanceOf(IllegalStateException.class);

        job.markRunning("p", NOW);
        job.recordSuccess("o", 1, 1, BigDecimal.ZERO, 1);
        assertThatThrownBy(() -> job.markRunning("p", NOW)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("리스 만료 회수는 실패 1회로 센다 — 이전 클레임은 펜싱에 걸리고, 3번째 회수면 FAILED")
    void 리스_만료_회수와_펜싱() {
        GenerationJob job = GenerationJob.queue(1L, "k");
        job.markRunning("p", NOW.plusSeconds(600));
        assertThat(job.getNextRetryAt()).isEqualTo(NOW.plusSeconds(600));
        int firstClaim = job.getAttempts();
        assertThat(job.isHeldBy(firstClaim)).isTrue();

        job.expireLease(NOW);
        assertThat(job.getStatus()).isEqualTo(JobStatus.RETRYING);
        assertThat(job.getErrorCode()).isEqualTo(GenerationJob.ERROR_LEASE_EXPIRED);
        job.markRunning("p", NOW);
        assertThat(job.isHeldBy(firstClaim)).as("회수된 옛 클레임").isFalse();

        job.expireLease(NOW);
        job.markRunning("p", NOW);
        job.expireLease(NOW);
        assertThat(job.isFailed()).isTrue();
        assertThat(job.getAttempts()).isEqualTo(3);
    }
}
