package com.contentops.review.web.dto;

import com.contentops.review.domain.ReviewAction;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 반려 사유 필수 규칙은 action 에 따라 달라서 Bean Validation 이 아니라 서비스에서 본다(REJECT_REASON_REQUIRED). */
public record ReviewRequest(
        @NotNull ReviewAction action,
        @Size(max = 1000) String comment) {
}
