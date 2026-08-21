package com.eventticketing.admin.dto.account;

import com.eventticketing.core.admin.AdminAuditAction;
import com.eventticketing.core.admin.AdminAuditLog;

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
