package com.eventticketing.domain.payment;

public record PaymentRefundOperation(
        Long paymentId,
        String paymentKey,
        Payment payment,
        boolean gatewayCancelRequired
) {

    public PaymentRefundOperation(Long paymentId, String paymentKey) {
        this(paymentId, paymentKey, null, true);
    }
}
