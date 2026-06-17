package com.eventticketing.dto.payment;

import com.eventticketing.domain.payment.Payment;
import com.eventticketing.domain.payment.PaymentStatus;

public record PaymentReadyResponse(
        Long paymentId,
        Long reservationId,
        String orderId,
        Long amount,
        PaymentStatus status,
        String clientKey,
        String orderName,
        String successUrl,
        String failUrl
) {

    public static PaymentReadyResponse from(
            Payment payment,
            String clientKey,
            String orderName,
            String successUrl,
            String failUrl
    ) {
        return new PaymentReadyResponse(
                payment.getId(),
                payment.getReservationId(),
                payment.getOrderId(),
                payment.getAmount(),
                payment.getStatus(),
                clientKey,
                orderName,
                successUrl,
                failUrl
        );
    }
}
