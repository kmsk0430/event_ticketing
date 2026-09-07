package com.eventticketing.user.dto.payment;

import com.eventticketing.core.payment.Payment;
import com.eventticketing.core.payment.PaymentProvider;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.core.payment.client.TossCardCompany;

import java.time.OffsetDateTime;

public record PaymentResponse(
        Long paymentId,
        Long reservationId,
        String orderId,
        String paymentKey,
        Long amount,
        PaymentStatus status,
        PaymentProvider provider,
        String method,
        String cardIssuerCode,
        String cardIssuerName,
        String cardAcquirerCode,
        String cardAcquirerName,
        String cardNumber,
        String cardType,
        Integer installmentPlanMonths,
        String receiptUrl,
        OffsetDateTime approvedAt,
        String easyPayProvider
) {

    public PaymentResponse(
            Long paymentId,
            Long reservationId,
            String orderId,
            String paymentKey,
            Long amount,
            PaymentStatus status,
            PaymentProvider provider
    ) {
        this(
                paymentId,
                reservationId,
                orderId,
                paymentKey,
                amount,
                status,
                provider,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );
    }

    public static PaymentResponse from(Payment payment) {
        return new PaymentResponse(
                payment.getId(),
                payment.getReservationId(),
                payment.getOrderId(),
                payment.getPaymentKey(),
                payment.getAmount(),
                payment.getStatus(),
                payment.getProvider(),
                payment.getMethod(),
                payment.getCardIssuerCode(),
                TossCardCompany.displayNameOf(payment.getCardIssuerCode()),
                payment.getCardAcquirerCode(),
                TossCardCompany.displayNameOf(payment.getCardAcquirerCode()),
                payment.getCardNumber(),
                payment.getCardType(),
                payment.getInstallmentPlanMonths(),
                payment.getReceiptUrl(),
                payment.getApprovedAt(),
                payment.getEasyPayProvider()
        );
    }
}
