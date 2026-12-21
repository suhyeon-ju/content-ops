package com.contentops.job.worker;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * app.worker.* (CLAUDE.md 7장).
 * leaseSeconds: 클레임 후 이 시간 안에 결과가 없으면 워커가 죽은 것으로 보고 회수한다.
 * 배치를 순차 처리하므로 batchSize × LLM 최대 소요(Gemini 연결 5초 + 읽기 30초 = 35초) = 350초보다 커야 한다.
 * 짧으면 살아 있는 워커의 job 을 뺏는다(펜싱으로 결과 중복 저장은 막지만 LLM 비용이 두 번 든다).
 */
@ConfigurationProperties(prefix = "app.worker")
public record WorkerProperties(
        @DefaultValue("3000") long pollIntervalMs,
        @DefaultValue("10") int batchSize,
        @DefaultValue("600") long leaseSeconds) {
}
