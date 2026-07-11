package com.eventticketing.dto.payment;

import com.eventticketing.domain.payment.Payment;
import com.eventticketing.domain.payment.PaymentCancellationType;
import com.eventticketing.domain.payment.PaymentProvider;
import com.eventticketing.domain.payment.PaymentStatus;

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
                payment.getCancellationType(),
                payment.getRecoveryRetryCount(),
                payment.isManualReviewRequired(),
                payment.getNextRecoveryAt(),
                payment.getUpdatedAt()
        );
    }
}
