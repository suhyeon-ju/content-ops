package com.contentops.auth.jwt;

import com.contentops.auth.domain.Member;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** access / refresh 토큰 발급. 검증은 {@link JwtConfig} 의 디코더가 맡는다. */
@Component
@RequiredArgsConstructor
public class JwtTokenProvider {

    private final JwtEncoder jwtEncoder;
    private final JwtProperties properties;

    /** access 토큰: sub = memberId, roles = [역할]. 30분 동안 DB 조회 없이 권한을 판단하는 데 쓴다. */
    public String issueAccessToken(Member member) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtConfig.ISSUER)
                .subject(String.valueOf(member.getId()))
                .issuedAt(now)
                .expiresAt(now.plus(properties.accessTtl()))
                .claim(JwtConfig.CLAIM_TYPE, JwtConfig.TYPE_ACCESS)
                .claim(JwtConfig.CLAIM_ROLES, List.of(member.getRole().name()))
                .build();
        return encode(claims);
    }

    /**
     * refresh 토큰: 역할을 담지 않는다(재발급 때 DB 에서 최신 역할을 다시 읽는다).
     * jti 는 Redis 에 저장된 "현재 유효한 refresh" 와 대조하는 데 쓴다.
     */
    public IssuedRefreshToken issueRefreshToken(Long memberId) {
        Instant now = Instant.now();
        String jti = UUID.randomUUID().toString();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtConfig.ISSUER)
                .subject(String.valueOf(memberId))
                .id(jti)
                .issuedAt(now)
                .expiresAt(now.plus(properties.refreshTtl()))
                .claim(JwtConfig.CLAIM_TYPE, JwtConfig.TYPE_REFRESH)
                .build();
        return new IssuedRefreshToken(encode(claims), jti);
    }

    public long accessTtlSeconds() {
        return properties.accessTtl().toSeconds();
    }

    private String encode(JwtClaimsSet claims) {
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    public record IssuedRefreshToken(String token, String jti) {
    }
}
