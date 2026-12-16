package com.contentops.job.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface GenerationJobRepository extends JpaRepository<GenerationJob, Long> {

    /** 유니크 제약 uk_job_content_idempotency(content_id, idempotency_key) 의 인덱스를 그대로 탄다. */
    Optional<GenerationJob> findByContentIdAndIdempotencyKey(Long contentId, String idempotencyKey);
}
