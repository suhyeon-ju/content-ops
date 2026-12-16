package com.contentops.content.service;

import com.contentops.common.error.BusinessException;
import com.contentops.common.error.ErrorCode;
import com.contentops.common.web.PageResponse;
import com.contentops.content.config.ContentCacheConfig;
import com.contentops.content.domain.Content;
import com.contentops.content.domain.ContentRepository;
import com.contentops.content.domain.ContentStatus;
import com.contentops.content.web.dto.ContentCreateRequest;
import com.contentops.content.web.dto.ContentResponse;
import com.contentops.content.web.dto.ContentSummaryResponse;
import com.contentops.content.web.dto.ContentUpdateRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ContentService {

    // 같은 created_at 이 여러 건이면 페이지 경계에서 순서가 흔들리므로 id 로 한 번 더 정렬한다.
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final ContentRepository contentRepository;

    @Transactional
    public ContentResponse create(Long memberId, ContentCreateRequest request) {
        Content saved = contentRepository.save(Content.draft(memberId, request.title(), request.body()));
        return ContentResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public PageResponse<ContentSummaryResponse> list(ContentStatus status, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, NEWEST_FIRST);
        Page<Content> result = (status == null)
                ? contentRepository.findAll(pageable)
                : contentRepository.findByStatus(status, pageable);
        return PageResponse.of(result, ContentSummaryResponse::from);
    }

    /** 캐시에 있으면 DB 를 보지 않는다. 없는 id(404)는 예외라 캐시에 남지 않는다. */
    @Cacheable(cacheNames = ContentCacheConfig.CONTENT_DETAIL, key = "#id")
    @Transactional(readOnly = true)
    public ContentResponse getDetail(Long id) {
        return ContentResponse.from(findOrThrow(id));
    }

    @CacheEvict(cacheNames = ContentCacheConfig.CONTENT_DETAIL, key = "#id")
    @Transactional
    public ContentResponse update(Long memberId, Long id, ContentUpdateRequest request) {
        Content content = findOwnedOrThrow(memberId, id);
        if (!content.getVersion().equals(request.version())) {
            throw new BusinessException(ErrorCode.CONCURRENT_MODIFICATION);
        }
        content.edit(request.title(), request.body());
        // 응답에 올라간 version 을 쓰려면 UPDATE 를 지금 실행해야 한다(커밋 때 실행되면 version 이 하나 작게 나간다).
        contentRepository.flush();
        return ContentResponse.from(content);
    }

    /** 생성 요청 등 다른 서비스도 같은 404/403 규칙을 쓰도록 공개한다. */
    public Content findOwnedOrThrow(Long memberId, Long id) {
        Content content = findOrThrow(id);
        if (!content.isOwnedBy(memberId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "본인이 만든 콘텐츠만 변경할 수 있습니다.");
        }
        return content;
    }

    private Content findOrThrow(Long id) {
        return contentRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "콘텐츠를 찾을 수 없습니다."));
    }
}
