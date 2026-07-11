package com.eventticketing.domain.payment.gateway;

import java.time.OffsetDateTime;

public record PaymentMethodDetails(
        String method,
        String cardIssuerCode,
        String cardAcquirerCode,
        String cardNumber,
        String cardType,
        Integer installmentPlanMonths,
        String receiptUrl,
        OffsetDateTime approvedAt,
        String easyPayProvider
) {
}
