package com.contentops.auth.jwt;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("JWT secret 기동 검사")
class JwtSecretPolicyTest {

    private static final String DUMMY = JwtSecretPolicy.LOCAL_DUMMY_PREFIX + "dummy-jwt-secret-for-test-0000000";
    private static final String REAL = "a-real-secret-that-is-long-enough-32bytes!!";

    @Test
    @DisplayName("비어 있으면 기동 실패")
    void 빈_값은_실패() {
        assertThatThrownBy(() -> JwtSecretPolicy.validate("", false)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> JwtSecretPolicy.validate(null, true)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("32바이트 미만이면 기동 실패")
    void 짧으면_실패() {
        assertThatThrownBy(() -> JwtSecretPolicy.validate("too-short", false)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("local 이 아닌 프로파일에서 더미 secret 이면 기동 실패, local 에서는 허용")
    void 더미는_local_에서만() {
        assertThatThrownBy(() -> JwtSecretPolicy.validate(DUMMY, false)).isInstanceOf(IllegalStateException.class);
        assertThatCode(() -> JwtSecretPolicy.validate(DUMMY, true)).doesNotThrowAnyException();
        assertThatCode(() -> JwtSecretPolicy.validate(REAL, false)).doesNotThrowAnyException();
    }
}
