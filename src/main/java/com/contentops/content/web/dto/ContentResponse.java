package com.contentops.content.web.dto;

import com.contentops.content.domain.Content;
import com.contentops.content.domain.ContentStatus;

import java.time.Instant;

/** 콘텐츠 상세. Redis 캐시 값으로도 쓰이므로 엔티티가 아니라 이 record 를 저장한다. */
public record ContentResponse(
        Long id,
        String title,
        String body,
        ContentStatus status,
        Long creatorId,
        Long version,
        Instant publishedAt,
        Instant createdAt,
        Instant updatedAt) {

    public static ContentResponse from(Content c) {
        return new ContentResponse(c.getId(), c.getTitle(), c.getBody(), c.getStatus(), c.getCreatorId(),
                c.getVersion(), c.getPublishedAt(), c.getCreatedAt(), c.getUpdatedAt());
    }
}
