package com.contentops.review.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ReviewRepository extends JpaRepository<Review, Long> {

    /** V1 인덱스 idx_review_content(content_id) 를 탄다. */
    List<Review> findByContentIdOrderByIdAsc(Long contentId);
}
