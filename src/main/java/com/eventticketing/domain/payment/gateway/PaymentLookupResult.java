package com.eventticketing.domain.payment.gateway;

public record PaymentLookupResult(
        String paymentKey,
        String orderId,
        Long amount,
        PaymentGatewayStatus status
) {

    public boolean isApproved() {
        return status == PaymentGatewayStatus.DONE;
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
