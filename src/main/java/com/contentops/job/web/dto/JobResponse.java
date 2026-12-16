package com.contentops.job.web.dto;

import com.contentops.job.domain.GenerationJob;
import com.contentops.job.domain.JobStatus;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * job 상태·계측값. prompt·output 원문은 넣지 않는다 — 크기가 크고, 결과물은 콘텐츠 상세로 본다.
 */
public record JobResponse(
        Long id,
        Long contentId,
        JobStatus status,
        int attempts,
        int maxAttempts,
        Integer promptTokens,
        Integer completionTokens,
        BigDecimal costUsd,
        Integer latencyMs,
        String errorCode,
        Instant nextRetryAt,
        Instant createdAt,
        Instant updatedAt) {

    public static JobResponse from(GenerationJob j) {
        return new JobResponse(j.getId(), j.getContentId(), j.getStatus(), j.getAttempts(), j.getMaxAttempts(),
                j.getPromptTokens(), j.getCompletionTokens(), j.getCostUsd(), j.getLatencyMs(), j.getErrorCode(),
                j.getNextRetryAt(), j.getCreatedAt(), j.getUpdatedAt());
    }
}
