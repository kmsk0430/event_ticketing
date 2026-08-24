package com.eventticketing.core.admin;

import com.eventticketing.global.config.jpa.BaseEntity;
import com.eventticketing.global.config.jpa.EnumConverters;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AdminAuditLog extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long actorMemberId;

    private Long targetMemberId;

    @Convert(converter = EnumConverters.AdminAuditActionConverter.class)
    @Column(nullable = false, length = 50)
    private AdminAuditAction action;

    @Column(length = 1000)
    private String details;

    private AdminAuditLog(Long actorMemberId, Long targetMemberId, AdminAuditAction action, String details) {
        this.actorMemberId = actorMemberId;
        this.targetMemberId = targetMemberId;
        this.action = action;
        this.details = details;
    }

    public static AdminAuditLog create(
            Long actorMemberId,
            Long targetMemberId,
            AdminAuditAction action,
            String details
    ) {
        return new AdminAuditLog(actorMemberId, targetMemberId, action, details);
    }
}
