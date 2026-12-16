package com.contentops.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * 요청마다 traceId 를 만들어 MDC 와 응답 헤더(X-Trace-Id)에 넣는다.
 * Security 필터보다 먼저 돌아야 401/403 응답에도 traceId 가 붙으므로 가장 높은 우선순위로 둔다.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    public static final String MDC_KEY = "traceId";
    public static final String HEADER = "X-Trace-Id";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // 클라이언트가 보낸 값은 로그 위조에 쓰일 수 있어 받지 않고 서버가 새로 만든다.
        String traceId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        MDC.put(MDC_KEY, traceId);
        response.setHeader(HEADER, traceId);
        try {
            chain.doFilter(request, response);
        } finally {
            // 스레드 풀 재사용 시 다른 요청에 traceId 가 새지 않도록 반드시 지운다.
            MDC.remove(MDC_KEY);
        }
    }
}
