package com.eventticketing.admin.dto.payment;

import com.eventticketing.core.payment.failure.PaymentFailure;
import com.eventticketing.core.payment.failure.PaymentFailureType;

import java.time.LocalDateTime;

public record PaymentFailureResponse(
        Long failureId,
        Long paymentId,
        PaymentFailureType type,
        String message,
        int retryCount,
        boolean resolved,
        LocalDateTime createdAt
) {

    public static PaymentFailureResponse from(PaymentFailure failure) {
        return new PaymentFailureResponse(
                failure.getId(),
                failure.getPaymentId(),
                failure.getType(),
                failure.getMessage(),
                failure.getRetryCount(),
                failure.isResolved(),
                failure.getCreatedAt()
        );
    }
}
