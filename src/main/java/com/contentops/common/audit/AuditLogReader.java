package com.contentops.common.audit;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 감사 로그 조회용 내부 메서드. 계약(6장)에 조회 API 가 없으므로 HTTP 로 열지 않는다(테스트·향후 관리 기능용).
 * 수정·삭제 메서드는 만들지 않는다.
 */
@Component
@RequiredArgsConstructor
public class AuditLogReader {

    private final AuditLogRepository repository;

    @Transactional(readOnly = true)
    public List<AuditLog> findByTarget(String targetType, Long targetId) {
        return repository.findByTargetTypeAndTargetIdOrderByIdAsc(targetType, targetId);
    }

    @Transactional(readOnly = true)
    public List<AuditLog> findByActorAndAction(Long actorId, String action) {
        return repository.findByActorIdAndActionOrderByIdAsc(actorId, action);
    }
}
