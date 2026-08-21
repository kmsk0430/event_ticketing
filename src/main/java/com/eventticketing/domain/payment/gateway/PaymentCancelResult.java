package com.eventticketing.domain.payment.gateway;

public record PaymentCancelResult(
        String paymentKey,
        String orderId,
        Long totalAmount,
        PaymentGatewayStatus status
) {

    public PaymentCancelResult(String paymentKey, String orderId, Long totalAmount) {
        this(paymentKey, orderId, totalAmount, PaymentGatewayStatus.CANCELED);
    }
}
