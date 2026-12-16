package com.contentops.review.domain;

import com.contentops.content.domain.ContentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/** 검수 이력(V1 review). 승인/반려 한 건 = 상태 전이 한 건. 만든 뒤 바뀌지 않는다. */
@Entity
@Table(name = "review")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Review {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "content_id", nullable = false, updatable = false)
    private Long contentId;

    @Column(name = "reviewer_id", nullable = false, updatable = false)
    private Long reviewerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private ReviewAction action;

    @Column(length = 1000, updatable = false)
    private String comment;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", nullable = false, length = 30, updatable = false)
    private ContentStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 30, updatable = false)
    private ContentStatus toStatus;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    private Review(Long contentId, Long reviewerId, ReviewAction action, String comment,
                   ContentStatus fromStatus, ContentStatus toStatus) {
        this.contentId = contentId;
        this.reviewerId = reviewerId;
        this.action = action;
        this.comment = comment;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
    }

    public static Review record(Long contentId, Long reviewerId, ReviewAction action, String comment,
                                ContentStatus fromStatus) {
        return new Review(contentId, reviewerId, action, comment, fromStatus, action.targetStatus());
    }
}
