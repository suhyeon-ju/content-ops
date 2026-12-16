package com.contentops.auth.config;

import com.contentops.common.audit.AccessDeniedAuditor;
import com.contentops.common.error.ErrorCode;
import com.contentops.common.error.ErrorResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 필터 단계(컨트롤러 도달 전)에서 난 401/403 도 컨트롤러 에러와 같은 JSON 규약으로 내보낸다.
 * 기본 동작(빈 본문 401, 로그인 페이지 302 리다이렉트)은 API 클라이언트가 처리하기 어렵다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SecurityErrorHandlers {

    private final ObjectMapper objectMapper;
    private final AccessDeniedAuditor accessDeniedAuditor;

    public AuthenticationEntryPoint authenticationEntryPoint() {
        return (request, response, e) -> write(response, ErrorCode.UNAUTHORIZED);
    }

    public AccessDeniedHandler accessDeniedHandler() {
        return (request, response, e) -> {
            log.info("access denied uri={}", request.getRequestURI());
            accessDeniedAuditor.record(request, "FILTER");
            write(response, ErrorCode.FORBIDDEN);
        };
    }

    private void write(HttpServletResponse response, ErrorCode code) throws IOException {
        response.setStatus(code.status().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getWriter(), ErrorResponse.of(code));
    }
}
