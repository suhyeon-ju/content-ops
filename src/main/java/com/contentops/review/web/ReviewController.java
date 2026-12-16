package com.contentops.review.web;

import com.contentops.content.web.dto.ContentResponse;
import com.contentops.review.service.ReviewService;
import com.contentops.review.web.dto.ReviewRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 검수는 REVIEWER, 발행은 ADMIN 만. 소유권 확인은 없다 — 남의 글을 검수·발행하는 것이 이 역할들의 일이다.
 * 역할 위계를 두지 않아(MemberRole) ADMIN 도 검수할 수 없다: 승인과 발행을 한 사람이 혼자 끝내지 못하게.
 */
@Profile("api")
@RestController
@RequiredArgsConstructor
public class ReviewController {

    private final ReviewService reviewService;

    @PostMapping("/api/contents/{id}/review")
    @PreAuthorize("hasRole('REVIEWER')")
    public ContentResponse review(@AuthenticationPrincipal Jwt jwt,
                                  @PathVariable Long id,
                                  @Valid @RequestBody ReviewRequest request) {
        return reviewService.review(Long.valueOf(jwt.getSubject()), id, request);
    }

    @PostMapping("/api/contents/{id}/publish")
    @PreAuthorize("hasRole('ADMIN')")
    public ContentResponse publish(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return reviewService.publish(Long.valueOf(jwt.getSubject()), id);
    }
}
