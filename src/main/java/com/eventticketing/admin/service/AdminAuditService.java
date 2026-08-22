package com.eventticketing.admin.service;

import com.eventticketing.core.admin.AdminAuditAction;
import com.eventticketing.core.admin.AdminAuditLog;

import com.eventticketing.core.admin.AdminAuditLogRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminAuditService {

    private final AdminAuditLogRepository adminAuditLogRepository;

    @Transactional
    public void recordSeatPriceUpdate(Long actorMemberId, String details) {
        adminAuditLogRepository.save(AdminAuditLog.create(
                actorMemberId,
                null,
                AdminAuditAction.SEAT_PRICE_UPDATED,
                details
        ));
    }

    @Transactional
    public void recordPaymentRecovery(Long actorMemberId, String details) {
        adminAuditLogRepository.save(AdminAuditLog.create(
                actorMemberId,
                null,
                AdminAuditAction.PAYMENT_RECOVERY_EXECUTED,
                details
        ));
    }
}
