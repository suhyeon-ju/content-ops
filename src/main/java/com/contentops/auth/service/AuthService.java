package com.contentops.auth.service;

import com.contentops.auth.domain.Member;
import com.contentops.auth.jwt.JwtTokenProvider;
import com.contentops.auth.jwt.JwtTokenProvider.IssuedRefreshToken;
import com.contentops.auth.jwt.RefreshTokenStore;
import com.contentops.auth.web.dto.TokenResponse;
import com.contentops.common.error.BusinessException;
import com.contentops.common.error.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;

/**
 * 토큰 발급·재발급·로그아웃. 트랜잭션이 필요한 DB 작업은 MemberService 에 맡기고,
 * 여기서는 Redis 와 JWT 만 다룬다(Redis 호출을 DB 트랜잭션 안에 넣지 않기 위해).
 */
@Slf4j
@Service
public class AuthService {

    private final MemberService memberService;
    private final JwtTokenProvider tokenProvider;
    private final RefreshTokenStore refreshTokenStore;
    private final JwtDecoder refreshTokenDecoder;

    public AuthService(MemberService memberService,
                       JwtTokenProvider tokenProvider,
                       RefreshTokenStore refreshTokenStore,
                       @Qualifier("refreshTokenDecoder") JwtDecoder refreshTokenDecoder) {
        this.memberService = memberService;
        this.tokenProvider = tokenProvider;
        this.refreshTokenStore = refreshTokenStore;
        this.refreshTokenDecoder = refreshTokenDecoder;
    }

    /** 로그인 성공 직후 호출. 이전 refresh 는 덮어써져 무효가 된다. */
    public TokenResponse issueTokens(Member member) {
        IssuedRefreshToken refresh = tokenProvider.issueRefreshToken(member.getId());
        refreshTokenStore.save(member.getId(), refresh.jti());
        return TokenResponse.bearer(tokenProvider.issueAccessToken(member), refresh.token(),
                tokenProvider.accessTtlSeconds());
    }

    /**
     * refresh 로 access 재발급 + refresh 회전.
     * 서명·만료·종류 검증(JWT) → Redis 의 현재 jti 와 일치하는지(서버 측 폐기 여부) → 원자적 교체.
     * 한 번 쓴 refresh 를 다시 내면 Redis 값과 달라 401 이 된다 — 탈취된 토큰의 재사용을 막는다.
     */
    public TokenResponse refresh(String refreshToken) {
        Jwt jwt = decodeRefresh(refreshToken);
        Long memberId = Long.valueOf(jwt.getSubject());

        IssuedRefreshToken next = tokenProvider.issueRefreshToken(memberId);
        if (!refreshTokenStore.rotate(memberId, jwt.getId(), next.jti())) {
            log.info("refresh rejected: reused or revoked memberId={}", memberId);
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "만료되었거나 이미 사용된 refresh 토큰입니다.");
        }
        // 역할이 바뀌었을 수 있으니 DB 에서 최신 회원 정보로 access 를 만든다.
        Member member = memberService.getById(memberId);
        return TokenResponse.bearer(tokenProvider.issueAccessToken(member), next.token(),
                tokenProvider.accessTtlSeconds());
    }

    /** refresh 만 폐기한다. 이미 발급된 access 는 만료(최대 30분)까지 유효하다 — 블랙리스트를 두지 않은 트레이드오프. */
    public void logout(Long memberId) {
        refreshTokenStore.delete(memberId);
    }

    private Jwt decodeRefresh(String token) {
        try {
            return refreshTokenDecoder.decode(token);
        } catch (JwtException e) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "유효하지 않은 refresh 토큰입니다.");
        }
    }
}
