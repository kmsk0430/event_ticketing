package com.eventticketing.dto.payment;

public record TossConfirmRequest(
        String paymentKey,
        String orderId,
        Long amount
) {
}
