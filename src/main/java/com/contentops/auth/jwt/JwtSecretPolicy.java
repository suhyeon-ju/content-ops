package com.contentops.auth.jwt;

import java.nio.charset.StandardCharsets;

/**
 * JWT secret 기동 검사. 잘못된 secret 으로 "일단 뜨는" 것보다 기동 실패가 안전하다.
 * 1) 비어 있으면 실패  2) HS256 최소 길이(256bit = 32byte) 미만이면 실패
 * 3) local 이 아닌데 저장소에 공개된 더미값을 쓰면 실패 — 누구나 토큰을 위조할 수 있게 되기 때문이다.
 */
public final class JwtSecretPolicy {

    static final String LOCAL_DUMMY_PREFIX = "local-only-";
    private static final int MIN_BYTES = 32;

    private JwtSecretPolicy() {
    }

    public static void validate(String secret, boolean localProfile) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("JWT_SECRET 환경변수가 비어 있습니다. 32바이트 이상 임의 문자열을 설정하세요.");
        }
        if (secret.getBytes(StandardCharsets.UTF_8).length < MIN_BYTES) {
            throw new IllegalStateException("JWT_SECRET 은 HS256 을 위해 32바이트 이상이어야 합니다.");
        }
        if (!localProfile && secret.startsWith(LOCAL_DUMMY_PREFIX)) {
            throw new IllegalStateException("local 전용 더미 JWT secret 은 local 프로파일에서만 쓸 수 있습니다. JWT_SECRET 을 설정하세요.");
        }
    }
}
