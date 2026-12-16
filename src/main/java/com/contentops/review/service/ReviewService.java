package com.contentops.review.service;

import com.contentops.common.audit.AuditLogger;
import com.contentops.common.error.BusinessException;
import com.contentops.common.error.ErrorCode;
import com.contentops.content.config.ContentCacheConfig;
import com.contentops.content.domain.Content;
import com.contentops.content.domain.ContentRepository;
import com.contentops.content.domain.ContentStatus;
import com.contentops.content.service.ContentService;
import com.contentops.content.web.dto.ContentResponse;
import com.contentops.review.domain.Review;
import com.contentops.review.domain.ReviewRepository;
import com.contentops.review.web.dto.ReviewRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * 사람 검수(HITL)와 발행. 상태 변경 + review/audit_log 기록이 한 트랜잭션이다(CLAUDE.md 5장 ①).
 */
@Service
@RequiredArgsConstructor
public class ReviewService {

    private final ContentService contentService;
    private final ContentRepository contentRepository;
    private final ReviewRepository reviewRepository;
    private final AuditLogger auditLogger;

    @CacheEvict(cacheNames = ContentCacheConfig.CONTENT_DETAIL, key = "#contentId")
    @Transactional
    public ContentResponse review(Long reviewerId, Long contentId, ReviewRequest request) {
        String comment = request.comment() == null ? null : request.comment().strip();
        if (request.action().commentRequired() && (comment == null || comment.isEmpty())) {
            throw new BusinessException(ErrorCode.REJECT_REASON_REQUIRED);
        }

        Content content = contentService.findOrThrow(contentId);
        ContentStatus from = content.changeStatus(request.action().targetStatus());
        Review review = reviewRepository.save(Review.record(contentId, reviewerId, request.action(), comment, from));
        // 사유 원문은 review 테이블에 있으므로 감사 로그에는 review id 로만 연결한다(같은 텍스트를 두 곳에 복제하지 않는다).
        auditLogger.record(reviewerId, request.action().auditAction(), AuditLogger.TARGET_CONTENT, contentId,
                Map.of("from", from.name(), "to", content.getStatus().name(), "reviewId", review.getId()));

        contentRepository.flush(); // 응답의 version·updatedAt 을 확정
        return ContentResponse.from(content);
    }

    @CacheEvict(cacheNames = ContentCacheConfig.CONTENT_DETAIL, key = "#contentId")
    @Transactional
    public ContentResponse publish(Long adminId, Long contentId) {
        Content content = contentService.findOrThrow(contentId);
        ContentStatus from;
        try {
            from = content.publish(Instant.now());
        } catch (BusinessException e) {
            // 이 트랜잭션은 예외로 롤백되므로 실패 기록은 별도 트랜잭션으로 남긴다(AuditLogger.recordInNewTransaction).
            Map<String, Object> detail = new HashMap<>();
            detail.put("status", content.getStatus().name());
            detail.put("code", e.errorCode().name());
            auditLogger.recordInNewTransaction(adminId, AuditLogger.ACTION_PUBLISH_FAILED,
                    AuditLogger.TARGET_CONTENT, contentId, detail);
            throw e;
        }
        auditLogger.record(adminId, AuditLogger.ACTION_PUBLISHED, AuditLogger.TARGET_CONTENT, contentId,
                Map.of("from", from.name(), "to", content.getStatus().name()));

        contentRepository.flush();
        return ContentResponse.from(content);
    }
}
