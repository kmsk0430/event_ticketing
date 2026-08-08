package com.eventticketing.domain.admin;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminAuditService {

    private final AdminAuditLogRepository adminAuditLogRepository;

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
