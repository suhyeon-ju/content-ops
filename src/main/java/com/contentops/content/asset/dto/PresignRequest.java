package com.contentops.content.asset.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** 원본 파일명은 받지 않는다 — 저장 키에 사용자 입력을 넣으면 경로 조작(../)·인코딩 문제가 생긴다. */
public record PresignRequest(
        @NotBlank String contentType,
        @NotNull @Positive Long bytes) {
}
