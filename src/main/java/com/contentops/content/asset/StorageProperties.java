package com.contentops.content.asset;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * app.storage.* (CLAUDE.md 7장). 접근 키는 MINIO_ACCESS_KEY / MINIO_SECRET_KEY 환경변수로만 받는다.
 */
@ConfigurationProperties(prefix = "app.storage")
public record StorageProperties(
        String endpoint,
        @DefaultValue("contentops-assets") String bucket,
        @DefaultValue("10") long presignExpiryMinutes,
        String accessKey,
        String secretKey) {
}
