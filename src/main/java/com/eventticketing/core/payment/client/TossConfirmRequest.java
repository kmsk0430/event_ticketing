package com.eventticketing.core.payment.client;

public record TossConfirmRequest(
        String paymentKey,
        String orderId,
        Long amount
) {
}
