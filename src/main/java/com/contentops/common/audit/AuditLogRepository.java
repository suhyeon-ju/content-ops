package com.contentops.common.audit;

import org.springframework.data.repository.Repository;

import java.util.List;

/**
 * JpaRepository 대신 Repository 를 상속해 save 만 연다. delete·saveAll 로 기존 행을 덮어쓸 길을 코드 수준에서 막는다.
 */
interface AuditLogRepository extends Repository<AuditLog, Long> {

    AuditLog save(AuditLog auditLog);

    List<AuditLog> findByTargetTypeAndTargetIdOrderByIdAsc(String targetType, Long targetId);

    List<AuditLog> findByActorIdAndActionOrderByIdAsc(Long actorId, String action);
}
