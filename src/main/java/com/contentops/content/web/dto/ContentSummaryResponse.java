package com.contentops.content.web.dto;

import com.contentops.content.domain.Content;
import com.contentops.content.domain.ContentStatus;

import java.time.Instant;

/** 목록 한 줄. 본문(text)은 목록에서 빼서 페이지 응답 크기를 줄인다. */
public record ContentSummaryResponse(
        Long id,
        String title,
        ContentStatus status,
        Long creatorId,
        Instant createdAt,
        Instant updatedAt) {

    public static ContentSummaryResponse from(Content c) {
        return new ContentSummaryResponse(c.getId(), c.getTitle(), c.getStatus(), c.getCreatorId(),
                c.getCreatedAt(), c.getUpdatedAt());
    }
}
