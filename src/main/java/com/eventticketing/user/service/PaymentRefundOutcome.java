package com.eventticketing.user.service;

import com.eventticketing.core.payment.Payment;

import com.eventticketing.user.dto.payment.PaymentResponse;

public record PaymentRefundOutcome(PaymentResponse payment, boolean refundFinalized) {

    public static PaymentRefundOutcome finalized(Payment payment) {
        return new PaymentRefundOutcome(PaymentResponse.from(payment), true);
    }

    public static PaymentRefundOutcome pendingRecovery(Payment payment) {
        return new PaymentRefundOutcome(PaymentResponse.from(payment), false);
    }
}
