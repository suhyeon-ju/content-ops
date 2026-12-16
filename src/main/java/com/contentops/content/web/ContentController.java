package com.contentops.content.web;

import com.contentops.common.web.PageResponse;
import com.contentops.content.domain.ContentStatus;
import com.contentops.content.service.ContentService;
import com.contentops.content.web.dto.ContentCreateRequest;
import com.contentops.content.web.dto.ContentResponse;
import com.contentops.content.web.dto.ContentSummaryResponse;
import com.contentops.content.web.dto.ContentUpdateRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/**
 * 권한 2겹: 역할은 @PreAuthorize 로 여기서, 소유권은 ContentService 에서 본다(엔티티를 읽어야 알 수 있으므로).
 */
@Profile("api") // worker 파드는 같은 이미지라도 API 를 열지 않는다(health 만)
@RestController
@RequestMapping("/api/contents")
@RequiredArgsConstructor
public class ContentController {

    private final ContentService contentService;

    @PostMapping
    @PreAuthorize("hasRole('CREATOR')")
    public ResponseEntity<ContentResponse> create(@AuthenticationPrincipal Jwt jwt,
                                                  @Valid @RequestBody ContentCreateRequest request) {
        ContentResponse created = contentService.create(memberId(jwt), request);
        return ResponseEntity.created(URI.create("/api/contents/" + created.id())).body(created);
    }

    @GetMapping
    public PageResponse<ContentSummaryResponse> list(
            @RequestParam(required = false) ContentStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            // 상한이 없으면 size=100000 한 번으로 테이블 전체를 읽을 수 있다.
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return contentService.list(status, page, size);
    }

    @GetMapping("/{id}")
    public ContentResponse detail(@PathVariable Long id) {
        return contentService.getDetail(id);
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasRole('CREATOR')")
    public ContentResponse update(@AuthenticationPrincipal Jwt jwt,
                                  @PathVariable Long id,
                                  @Valid @RequestBody ContentUpdateRequest request) {
        return contentService.update(memberId(jwt), id, request);
    }

    private static Long memberId(Jwt jwt) {
        return Long.valueOf(jwt.getSubject());
    }
}
