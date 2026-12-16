package com.contentops.review.domain;

import com.contentops.common.audit.AuditLogger;
import com.contentops.content.domain.ContentStatus;

/**
 * 검수 결정. 결정 → 목표 상태를 enum 이 갖고 있어 서비스에 "if (APPROVE) ... else ..." 분기가 생기지 않는다.
 * 실제 허용 여부는 여전히 ContentStatus 전이표가 판단한다(REVIEW_REQUESTED 에서만 통과).
 */
public enum ReviewAction {

    APPROVE(ContentStatus.APPROVED, AuditLogger.ACTION_APPROVED, false),
    REJECT(ContentStatus.REJECTED, AuditLogger.ACTION_REJECTED, true);

    private final ContentStatus targetStatus;
    private final String auditAction;
    private final boolean commentRequired;

    ReviewAction(ContentStatus targetStatus, String auditAction, boolean commentRequired) {
        this.targetStatus = targetStatus;
        this.auditAction = auditAction;
        this.commentRequired = commentRequired;
    }

    public ContentStatus targetStatus() {
        return targetStatus;
    }

    public String auditAction() {
        return auditAction;
    }

    /** 반려는 사유가 있어야 작성자가 무엇을 고칠지 안다. */
    public boolean commentRequired() {
        return commentRequired;
    }
}
