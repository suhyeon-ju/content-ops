package com.contentops.auth.oauth;

import com.contentops.auth.domain.Member;
import com.contentops.auth.service.AuthService;
import com.contentops.auth.service.MemberService;
import com.contentops.auth.web.dto.TokenResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 구글 로그인 성공 → 회원 upsert → 우리 JWT 발급 → JSON 으로 응답.
 * 프론트가 없는 백오피스 API 라서 리다이렉트 대신 토큰을 본문으로 준다(스웨거·curl 로 바로 쓸 수 있게).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OAuth2LoginSuccessHandler implements AuthenticationSuccessHandler {

    private final MemberService memberService;
    private final AuthService authService;
    private final ObjectMapper objectMapper;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        OAuth2User user = (OAuth2User) authentication.getPrincipal();
        Member member = memberService.upsertGoogleMember(
                user.getAttribute("sub"), user.getAttribute("email"), user.getAttribute("name"));

        TokenResponse tokens = authService.issueTokens(member);
        log.info("oauth2 login success memberId={}", member.getId());

        // OAuth2 왕복(state 보관)에만 쓴 세션은 여기서 끝낸다. 이후 인증은 JWT 로만 한다.
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getWriter(), tokens);
    }
}
