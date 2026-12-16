package com.contentops.auth.jwt;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** app.jwt.* (CLAUDE.md 7장 설정 키 규약). secret 의 유효성은 {@link JwtSecretPolicy} 가 기동 시점에 검사한다. */
@ConfigurationProperties(prefix = "app.jwt")
public record JwtProperties(String secret, Duration accessTtl, Duration refreshTtl) {
}
