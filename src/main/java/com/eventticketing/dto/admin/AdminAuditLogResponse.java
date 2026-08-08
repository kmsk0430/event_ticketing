package com.eventticketing.dto.admin;

import com.eventticketing.domain.admin.AdminAuditAction;
import com.eventticketing.domain.admin.AdminAuditLog;

import java.time.LocalDateTime;

public record AdminAuditLogResponse(
        Long id,
        Long actorMemberId,
        Long targetMemberId,
        AdminAuditAction action,
        String details,
        LocalDateTime createdAt
) {
    public static AdminAuditLogResponse from(AdminAuditLog log) {
        return new AdminAuditLogResponse(
                log.getId(), log.getActorMemberId(), log.getTargetMemberId(),
                log.getAction(), log.getDetails(), log.getCreatedAt()
        );
    }
}
