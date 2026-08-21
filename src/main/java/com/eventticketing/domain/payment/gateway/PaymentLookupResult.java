package com.eventticketing.domain.payment.gateway;

public record PaymentLookupResult(
        String paymentKey,
        String orderId,
        Long amount,
        PaymentGatewayStatus status,
        PaymentMethodDetails methodDetails
) {

    public PaymentLookupResult(String paymentKey, String orderId, Long amount, PaymentGatewayStatus status) {
        this(paymentKey, orderId, amount, status, null);
    }

    public boolean isApproved() {
        return status == PaymentGatewayStatus.DONE;
    }

    public boolean isCanceled() {
        return status == PaymentGatewayStatus.CANCELED;
    }

    public boolean isFailedOrNotFound() {
        return isFailed() || status == PaymentGatewayStatus.NOT_FOUND;
    }

    public boolean isFailed() {
        return status == PaymentGatewayStatus.ABORTED
                || status == PaymentGatewayStatus.EXPIRED
                || status == PaymentGatewayStatus.CANCELED;
    }
}
