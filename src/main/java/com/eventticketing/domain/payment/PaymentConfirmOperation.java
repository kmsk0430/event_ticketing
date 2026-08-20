package com.eventticketing.domain.payment;

public record PaymentConfirmOperation(
        Long paymentId,
        Long memberId,
        Long reservationId,
        String orderId,
        String paymentKey,
        Long amount,
        Payment payment,
        boolean gatewayConfirmRequired
) {

    public PaymentConfirmOperation(
            Long paymentId,
            Long memberId,
            Long reservationId,
            String orderId,
            String paymentKey,
            Long amount
    ) {
        this(paymentId, memberId, reservationId, orderId, paymentKey, amount, null, true);
    }
}
