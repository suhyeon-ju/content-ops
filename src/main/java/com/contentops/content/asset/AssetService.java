package com.contentops.content.asset;

import com.contentops.common.error.BusinessException;
import com.contentops.common.error.ErrorCode;
import com.contentops.content.asset.dto.PresignRequest;
import com.contentops.content.asset.dto.PresignResponse;
import com.contentops.content.domain.Content;
import com.contentops.content.service.ContentService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

@Profile("api")
@Service
@RequiredArgsConstructor
public class AssetService {

    /** 허용 타입 → 확장자. 허용 목록 방식: 실행 파일·HTML(저장소 도메인에서 스크립트 실행) 업로드를 막는다. */
    static final Map<String, String> ALLOWED_TYPES = Map.of(
            "image/png", "png",
            "image/jpeg", "jpg",
            "image/webp", "webp",
            "application/pdf", "pdf");
    static final long MAX_BYTES = 10L * 1024 * 1024; // 10MB

    private final ContentService contentService;
    private final AssetRepository assetRepository;
    private final AssetStorage storage;

    /**
     * 트랜잭션 안에 presign 이 있지만 외부 호출이 아니다 — 서명은 로컬 HMAC 계산뿐이다(CLAUDE.md 7장 규칙 위반 아님).
     */
    @Transactional
    public PresignResponse presign(Long memberId, Long contentId, PresignRequest request) {
        String extension = ALLOWED_TYPES.get(request.contentType());
        if (extension == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "contentType: 허용되지 않은 형식입니다. 허용: " + ALLOWED_TYPES.keySet());
        }
        if (request.bytes() > MAX_BYTES) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "bytes: 최대 " + MAX_BYTES + " 바이트입니다.");
        }
        Content content = contentService.findOwnedOrThrow(memberId, contentId);
        content.assertEditable();

        // 키를 서버가 만든다: 콘텐츠별 폴더 + 추측 불가능한 UUID. 같은 키 덮어쓰기·남의 경로 쓰기가 불가능하다.
        String key = "contents/" + contentId + "/" + UUID.randomUUID() + "." + extension;
        Asset asset = assetRepository.save(new Asset(contentId, key, request.contentType(), request.bytes()));
        AssetStorage.PresignedUpload upload = storage.presignPut(key, request.contentType(), request.bytes());

        return new PresignResponse(asset.getId(), key, upload.url().toString(), "PUT", request.contentType(),
                upload.expiresAt());
    }
}
