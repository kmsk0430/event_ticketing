package com.eventticketing.domain.payment;

public record PaymentConfirmOperation(
        Long paymentId,
        Long memberId,
        Long reservationId,
        String orderId,
        String paymentKey,
        Long amount
) {
}
