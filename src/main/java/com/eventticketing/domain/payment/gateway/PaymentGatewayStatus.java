package com.eventticketing.domain.payment.gateway;

public enum PaymentGatewayStatus {
    READY,
    IN_PROGRESS,
    WAITING_FOR_DEPOSIT,
    DONE,
    CANCELED,
    PARTIAL_CANCELED,
    ABORTED,
    EXPIRED,
    NOT_FOUND,
    UNKNOWN
}
