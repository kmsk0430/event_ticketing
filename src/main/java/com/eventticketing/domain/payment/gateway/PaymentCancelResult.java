package com.eventticketing.domain.payment.gateway;

public record PaymentCancelResult(
        String paymentKey,
        String orderId,
        Long totalAmount
) {
}
