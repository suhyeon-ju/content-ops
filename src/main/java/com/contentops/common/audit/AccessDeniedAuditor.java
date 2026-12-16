package com.contentops.common.audit;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 403 을 감사 로그에 남긴다. 역할 부족(@PreAuthorize)·소유권 위반(서비스) 두 경로 모두 여기로 모은다.
 * 남는 것: 누가(actor) 어떤 메서드·경로를 왜(reason) 시도했는지. 토큰 값 등 비밀은 남기지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AccessDeniedAuditor {

    private final AuditLogger auditLogger;

    public void record(HttpServletRequest request, String reason) {
        try {
            auditLogger.recordInNewTransaction(currentMemberId(), AuditLogger.ACTION_ACCESS_DENIED,
                    AuditLogger.TARGET_API, null,
                    Map.of("method", request.getMethod(), "path", request.getRequestURI(), "reason", reason));
        } catch (RuntimeException e) {
            // 감사 기록 실패가 403 응답을 500 으로 바꾸면 안 된다. 놓친 기록은 로그로 남긴다.
            log.error("failed to write access-denied audit path={}", request.getRequestURI(), e);
        }
    }

    private static Long currentMemberId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Jwt jwt) {
            return Long.valueOf(jwt.getSubject());
        }
        return null;
    }
}
