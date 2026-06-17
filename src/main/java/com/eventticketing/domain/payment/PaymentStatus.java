package com.eventticketing.domain.payment;

public enum PaymentStatus {
    READY,
    CONFIRMING,
    APPROVED,
    FULFILLMENT_FAILED,
    CANCELING,
    CANCELED,
    CONFIRM_FAILED,
    CANCEL_FAILED
}
