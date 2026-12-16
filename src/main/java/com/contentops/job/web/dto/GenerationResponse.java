package com.contentops.job.web.dto;

import com.contentops.job.domain.JobStatus;
import com.contentops.job.service.GenerationResult;

public record GenerationResponse(Long jobId, JobStatus status) {

    public static GenerationResponse from(GenerationResult result) {
        return new GenerationResponse(result.jobId(), result.status());
    }
}
