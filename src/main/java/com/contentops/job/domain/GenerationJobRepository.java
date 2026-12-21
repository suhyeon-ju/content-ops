package com.contentops.job.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface GenerationJobRepository extends JpaRepository<GenerationJob, Long> {

    /** 유니크 제약 uk_job_content_idempotency(content_id, idempotency_key) 의 인덱스를 그대로 탄다. */
    Optional<GenerationJob> findByContentIdAndIdempotencyKey(Long contentId, String idempotencyKey);

    /**
     * 워커 클레임(CLAUDE.md 5장 ③). 반드시 트랜잭션 안에서 부른다.
     * FOR UPDATE: 고른 행을 잠가 다른 워커가 같은 행을 RUNNING 으로 바꾸지 못하게 한다.
     * SKIP LOCKED: 잠긴 행에서 기다리지 않고 건너뛴다 — 워커 2대가 서로 다른 job 을 바로 나눠 갖는다.
     * 조건·정렬이 V1 인덱스 idx_job_status_next_retry(status, next_retry_at) 와 맞는다.
     * RUNNING 도 포함한다: RUNNING 의 next_retry_at 은 리스 만료 시각이라, 지났으면 워커가 죽은 것으로 보고 회수한다.
     */
    @Query(value = """
            select * from generation_job
            where status in ('QUEUED', 'RETRYING', 'RUNNING') and next_retry_at <= now()
            order by next_retry_at
            limit :limit
            for update skip locked
            """, nativeQuery = true)
    List<GenerationJob> findClaimableForUpdate(@Param("limit") int limit);
}
