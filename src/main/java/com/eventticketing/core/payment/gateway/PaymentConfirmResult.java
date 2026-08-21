package com.eventticketing.core.payment.gateway;

public record PaymentConfirmResult(
        String paymentKey,
        String orderId,
        Long amount,
        PaymentMethodDetails methodDetails
) {

    public PaymentConfirmResult(String paymentKey, String orderId, Long amount) {
        this(paymentKey, orderId, amount, null);
    }
}
