package com.eventticketing.domain.payment.gateway;

public record PaymentConfirmResult(
        String paymentKey,
        String orderId,
        Long amount
) {
}
