package com.contentops.common.audit;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Map;

/**
 * 감사 로그 기록. Day 3 에서는 상태 전이만 기록한다(승인·반려·발행·403 은 Day 5).
 */
@Component
@RequiredArgsConstructor
public class AuditLogger {

    public static final String ACTION_STATUS_CHANGED = "CONTENT_STATUS_CHANGED";
    public static final String TARGET_CONTENT = "CONTENT";

    private final AuditLogRepository repository;

    /**
     * MANDATORY: 호출한 쪽의 트랜잭션에 반드시 합류한다. 트랜잭션 없이 부르면 바로 예외가 난다.
     * 상태 변경과 감사 로그가 함께 커밋되거나 함께 롤백되게 하려는 것이다(CLAUDE.md 5장 ①).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(Long actorId, String action, String targetType, Long targetId, Map<String, Object> detail) {
        repository.save(new AuditLog(actorId, action, targetType, targetId, detail, currentIp()));
    }

    /** 서비스가 HTTP 를 몰라도 되도록 IP 는 여기서 꺼낸다. 워커처럼 웹 요청이 없는 스레드에서는 null 이다. */
    private static String currentIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            HttpServletRequest request = attrs.getRequest();
            // X-Forwarded-For 는 클라이언트가 위조할 수 있어 쓰지 않는다. Ingress 신뢰 설정은 Day 6 에서 다룬다.
            return request.getRemoteAddr();
        }
        return null;
    }
}
