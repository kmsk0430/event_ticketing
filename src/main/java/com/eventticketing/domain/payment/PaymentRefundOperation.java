package com.eventticketing.domain.payment;

public record PaymentRefundOperation(
        Long paymentId,
        Long reservationId,
        String paymentKey
) {
}
