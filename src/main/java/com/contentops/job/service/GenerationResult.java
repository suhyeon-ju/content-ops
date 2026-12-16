package com.contentops.job.service;

import com.contentops.job.domain.GenerationJob;
import com.contentops.job.domain.JobStatus;

/**
 * 생성 요청 결과. created=false 는 "같은 키의 재요청이라 기존 job 을 돌려준다"는 뜻이다(컨트롤러가 202/200 을 고른다).
 */
public record GenerationResult(Long jobId, JobStatus status, boolean created) {

    static GenerationResult created(GenerationJob job) {
        return new GenerationResult(job.getId(), job.getStatus(), true);
    }

    static GenerationResult existing(GenerationJob job) {
        return new GenerationResult(job.getId(), job.getStatus(), false);
    }
}
