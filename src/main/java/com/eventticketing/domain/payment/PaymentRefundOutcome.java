package com.eventticketing.domain.payment;

import com.eventticketing.dto.payment.PaymentResponse;

public record PaymentRefundOutcome(PaymentResponse payment, boolean refundFinalized) {

    public static PaymentRefundOutcome finalized(Payment payment) {
        return new PaymentRefundOutcome(PaymentResponse.from(payment), true);
    }

    public static PaymentRefundOutcome pendingRecovery(Payment payment) {
        return new PaymentRefundOutcome(PaymentResponse.from(payment), false);
    }
}
