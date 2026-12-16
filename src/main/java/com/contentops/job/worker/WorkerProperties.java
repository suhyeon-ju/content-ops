package com.contentops.job.worker;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** app.worker.* (CLAUDE.md 7장). */
@ConfigurationProperties(prefix = "app.worker")
public record WorkerProperties(
        @DefaultValue("3000") long pollIntervalMs,
        @DefaultValue("10") int batchSize) {
}
