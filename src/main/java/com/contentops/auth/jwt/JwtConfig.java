package com.contentops.auth.jwt;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

/**
 * JWT 인코더/디코더. 외부 JWT 라이브러리 대신 Spring Security 가 이미 쓰는 Nimbus 를 그대로 쓴다.
 * access 와 refresh 는 같은 키로 서명하지만 "typ" 클레임으로 구분하고, 디코더를 따로 둬서
 * refresh 토큰을 Bearer 로 보내 API 를 호출하는 것을 막는다.
 */
@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class JwtConfig {

    public static final String ISSUER = "content-ops";
    public static final String CLAIM_TYPE = "typ";
    public static final String CLAIM_ROLES = "roles";
    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_REFRESH = "refresh";

    private final SecretKey key;

    public JwtConfig(JwtProperties properties, Environment environment) {
        JwtSecretPolicy.validate(properties.secret(), environment.acceptsProfiles(Profiles.of("local")));
        this.key = new SecretKeySpec(properties.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Bean
    public JwtEncoder jwtEncoder() {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    /** Security 의 Bearer 인증이 쓰는 디코더. access 토큰만 통과시킨다. */
    @Bean
    @Primary
    public JwtDecoder accessTokenDecoder() {
        return decoderFor(TYPE_ACCESS);
    }

    /** /api/auth/refresh 전용. refresh 토큰만 통과시킨다. */
    @Bean
    public JwtDecoder refreshTokenDecoder() {
        return decoderFor(TYPE_REFRESH);
    }

    private JwtDecoder decoderFor(String expectedType) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        // 기본 검증(만료·nbf) + 발급자 + 토큰 종류
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(ISSUER),
                tokenTypeValidator(expectedType)));
        return decoder;
    }

    private static OAuth2TokenValidator<Jwt> tokenTypeValidator(String expectedType) {
        OAuth2Error error = new OAuth2Error("invalid_token", "토큰 종류가 올바르지 않습니다.", null);
        return jwt -> expectedType.equals(jwt.getClaimAsString(CLAIM_TYPE))
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(error);
    }
}
