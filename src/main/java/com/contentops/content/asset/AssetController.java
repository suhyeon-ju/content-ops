package com.contentops.content.asset;

import com.contentops.content.asset.dto.PresignRequest;
import com.contentops.content.asset.dto.PresignResponse;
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

@Profile("api")
@RestController
@RequiredArgsConstructor
public class AssetController {

    private final AssetService assetService;

    /** CREATOR(본인 콘텐츠만, 소유권은 서비스에서). */
    @PostMapping("/api/contents/{id}/assets/presigned-url")
    @PreAuthorize("hasRole('CREATOR')")
    public PresignResponse presign(@AuthenticationPrincipal Jwt jwt,
                                   @PathVariable Long id,
                                   @Valid @RequestBody PresignRequest request) {
        return assetService.presign(Long.valueOf(jwt.getSubject()), id, request);
    }
}
