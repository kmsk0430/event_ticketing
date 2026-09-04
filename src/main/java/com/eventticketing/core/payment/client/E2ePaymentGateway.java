package com.eventticketing.core.payment.client;

import com.eventticketing.core.payment.gateway.PaymentCancelResult;
import com.eventticketing.core.payment.gateway.PaymentConfirmResult;
import com.eventticketing.core.payment.gateway.PaymentGateway;
import com.eventticketing.core.payment.gateway.PaymentGatewayStatus;
import com.eventticketing.core.payment.gateway.PaymentLookupResult;
import com.eventticketing.core.payment.gateway.PaymentMethodDetails;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 브라우저 통합 E2E에서만 사용하는 결정적 PG 대역이다.
 * 애플리케이션의 결제 상태 전이는 실제 서비스 계층을 통과하고 외부 Toss 호출만 대체한다.
 */
@Component
@Profile("e2e")
public class E2ePaymentGateway implements PaymentGateway {

    private final Map<String, ApprovedPayment> approvedPayments = new ConcurrentHashMap<>();

    @Override
    public PaymentConfirmResult confirm(String paymentKey, String orderId, Long amount) {
        PaymentMethodDetails method = new PaymentMethodDetails(
                "카드", "61", "31", "123456******7890", "신용",
                0, null, OffsetDateTime.now(), null
        );
        approvedPayments.put(paymentKey, new ApprovedPayment(orderId, amount, method, PaymentGatewayStatus.DONE));
        return new PaymentConfirmResult(paymentKey, orderId, amount, method);
    }

    @Override
    public PaymentLookupResult getPayment(String paymentKey) {
        ApprovedPayment payment = approvedPayments.get(paymentKey);
        if (payment == null) {
            return new PaymentLookupResult(paymentKey, null, null, PaymentGatewayStatus.NOT_FOUND);
        }
        return new PaymentLookupResult(
                paymentKey, payment.orderId(), payment.amount(), payment.status(), payment.method()
        );
    }

    @Override
    public PaymentCancelResult cancel(String paymentKey, String cancelReason, String idempotencyKey) {
        ApprovedPayment payment = approvedPayments.get(paymentKey);
        if (payment == null) {
            return new PaymentCancelResult(paymentKey, null, null, PaymentGatewayStatus.NOT_FOUND);
        }
        approvedPayments.put(paymentKey, payment.canceled());
        return new PaymentCancelResult(
                paymentKey, payment.orderId(), payment.amount(), PaymentGatewayStatus.CANCELED
        );
    }

    private record ApprovedPayment(
            String orderId,
            Long amount,
            PaymentMethodDetails method,
            PaymentGatewayStatus status
    ) {
        private ApprovedPayment canceled() {
            return new ApprovedPayment(orderId, amount, method, PaymentGatewayStatus.CANCELED);
        }
    }
}
