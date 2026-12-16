package com.contentops.content.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ContentRepository extends JpaRepository<Content, Long> {

    /** where status = ? order by created_at desc → V1 인덱스 idx_content_status_created(status, created_at desc) 를 탄다. */
    Page<Content> findByStatus(ContentStatus status, Pageable pageable);
}
