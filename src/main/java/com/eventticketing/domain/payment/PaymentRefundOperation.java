package com.eventticketing.domain.payment;

public record PaymentRefundOperation(
        Long paymentId,
        String paymentKey
) {
}
