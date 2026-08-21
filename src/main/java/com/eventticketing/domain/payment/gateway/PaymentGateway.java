package com.eventticketing.domain.payment.gateway;

public interface PaymentGateway {

    PaymentConfirmResult confirm(String paymentKey, String orderId, Long amount);

    PaymentLookupResult getPayment(String paymentKey);

    PaymentCancelResult cancel(String paymentKey, String cancelReason, String idempotencyKey);
}
