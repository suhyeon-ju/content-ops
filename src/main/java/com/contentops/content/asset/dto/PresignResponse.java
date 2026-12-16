package com.contentops.content.asset.dto;

import java.time.Instant;

/** 클라이언트는 uploadUrl 로 method(PUT) 요청을 보내고, Content-Type 헤더를 요청한 값 그대로 넣어야 한다. */
public record PresignResponse(Long assetId, String s3Key, String uploadUrl, String method, String contentType,
                              Instant expiresAt) {
}
