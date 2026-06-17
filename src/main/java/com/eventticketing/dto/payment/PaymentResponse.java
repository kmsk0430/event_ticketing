package com.eventticketing.dto.payment;

import com.eventticketing.domain.payment.Payment;
import com.eventticketing.domain.payment.PaymentProvider;
import com.eventticketing.domain.payment.PaymentStatus;

public record PaymentResponse(
        Long paymentId,
        Long reservationId,
        String orderId,
        String paymentKey,
        Long amount,
        PaymentStatus status,
        PaymentProvider provider
) {

    public static PaymentResponse from(Payment payment) {
        return new PaymentResponse(
                payment.getId(),
                payment.getReservationId(),
                payment.getOrderId(),
                payment.getPaymentKey(),
                payment.getAmount(),
                payment.getStatus(),
                payment.getProvider()
        );
    }
}
