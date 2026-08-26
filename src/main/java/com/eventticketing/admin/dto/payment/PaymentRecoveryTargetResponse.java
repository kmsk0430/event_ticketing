package com.eventticketing.admin.dto.payment;

import com.eventticketing.core.payment.Payment;
import com.eventticketing.core.payment.PaymentCancellationType;
import com.eventticketing.core.payment.PaymentProvider;
import com.eventticketing.core.payment.PaymentStatus;

import java.time.LocalDateTime;

public record PaymentRecoveryTargetResponse(
        Long paymentId,
        Long memberId,
        Long reservationId,
        String orderId,
        String paymentKey,
        Long amount,
        PaymentStatus status,
        PaymentProvider provider,
        String method,
        PaymentCancellationType cancellationType,
        int recoveryRetryCount,
        boolean manualReviewRequired,
        LocalDateTime nextRecoveryAt,
        LocalDateTime updatedAt
) {

    public static PaymentRecoveryTargetResponse from(Payment payment) {
        return new PaymentRecoveryTargetResponse(
                payment.getId(),
                payment.getMemberId(),
                payment.getReservationId(),
                payment.getOrderId(),
                payment.getPaymentKey(),
                payment.getAmount(),
                payment.getStatus(),
                payment.getProvider(),
                payment.getMethod(),
                payment.getCancellationType(),
                payment.getRecoveryRetryCount(),
                payment.isManualReviewRequired(),
                payment.getNextRecoveryAt(),
                payment.getUpdatedAt()
        );
    }
}
