package com.eventticketing.core.payment;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;
import com.eventticketing.core.payment.gateway.PaymentCancelResult;
import com.eventticketing.core.payment.gateway.PaymentGateway;
import com.eventticketing.core.payment.gateway.PaymentGatewayStatus;
import com.eventticketing.core.payment.gateway.PaymentGatewayUncertainException;
import com.eventticketing.core.payment.gateway.PaymentLookupResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentCancellationGatewayServiceTest {

    private static final String CANCEL_REASON = "Customer requested refund.";

    @Mock
    private PaymentGateway paymentGateway;

    @DisplayName("취소 응답이 전액 취소 상태면 성공으로 확정한다")
    @Test
    void cancel_canceledResponse_success() {
        Payment payment = cancelingPayment();
        when(paymentGateway.cancel("payment-key", CANCEL_REASON, payment.getCancellationIdempotencyKey()))
                .thenReturn(cancelResult(PaymentGatewayStatus.CANCELED));

        service().cancel(payment, CANCEL_REASON);

        verify(paymentGateway).cancel("payment-key", CANCEL_REASON, payment.getCancellationIdempotencyKey());
        verify(paymentGateway, times(0)).getPayment(any());
    }

    @DisplayName("취소 API가 200이어도 최종 상태가 CANCELED가 아니면 로컬 후처리를 거절한다")
    @Test
    void cancel_notFullyCanceled_rejected() {
        Payment payment = cancelingPayment();
        when(paymentGateway.cancel("payment-key", CANCEL_REASON, payment.getCancellationIdempotencyKey()))
                .thenReturn(cancelResult(PaymentGatewayStatus.PARTIAL_CANCELED));

        assertThatThrownBy(() -> service().cancel(payment, CANCEL_REASON))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.PAYMENT_CANCEL_MISMATCH);
    }

    @DisplayName("취소 timeout 후 조회가 CANCELED면 PG 재호출 없이 성공으로 확정한다")
    @Test
    void cancel_timeout_lookupCanceled_success() {
        Payment payment = cancelingPayment();
        PaymentGatewayUncertainException timeout = timeout();
        doThrow(timeout).when(paymentGateway)
                .cancel("payment-key", CANCEL_REASON, payment.getCancellationIdempotencyKey());
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(lookupResult(PaymentGatewayStatus.CANCELED));

        service().cancel(payment, CANCEL_REASON);

        verify(paymentGateway).cancel("payment-key", CANCEL_REASON, payment.getCancellationIdempotencyKey());
        verify(paymentGateway).getPayment("payment-key");
    }

    @DisplayName("취소 timeout 후 조회가 DONE이면 동일 멱등키로 취소 결과를 다시 받는다")
    @Test
    void cancel_timeout_lookupDone_retriesSameOperation() {
        Payment payment = cancelingPayment();
        when(paymentGateway.cancel("payment-key", CANCEL_REASON, payment.getCancellationIdempotencyKey()))
                .thenThrow(timeout())
                .thenReturn(cancelResult(PaymentGatewayStatus.CANCELED));
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(lookupResult(PaymentGatewayStatus.DONE));

        service().cancel(payment, CANCEL_REASON);

        verify(paymentGateway, times(2))
                .cancel("payment-key", CANCEL_REASON, payment.getCancellationIdempotencyKey());
    }

    @DisplayName("취소 timeout 후 조회도 종결 상태가 아니면 결과 불명확을 유지한다")
    @Test
    void cancel_timeout_lookupUnknown_remainsUncertain() {
        Payment payment = cancelingPayment();
        PaymentGatewayUncertainException timeout = timeout();
        doThrow(timeout).when(paymentGateway)
                .cancel("payment-key", CANCEL_REASON, payment.getCancellationIdempotencyKey());
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(lookupResult(PaymentGatewayStatus.UNKNOWN));

        assertThatThrownBy(() -> service().cancel(payment, CANCEL_REASON))
                .isSameAs(timeout);
    }

    @DisplayName("timeout 후 조회 결과의 주문 정보가 다르면 성공으로 오판하지 않는다")
    @Test
    void cancel_timeout_lookupIdentityMismatch_rejected() {
        Payment payment = cancelingPayment();
        doThrow(timeout()).when(paymentGateway)
                .cancel("payment-key", CANCEL_REASON, payment.getCancellationIdempotencyKey());
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult(
                        "payment-key", "different-order", 10000L, PaymentGatewayStatus.CANCELED));

        assertThatThrownBy(() -> service().cancel(payment, CANCEL_REASON))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.PAYMENT_LOOKUP_MISMATCH);
    }

    private PaymentCancellationGatewayService service() {
        return new PaymentCancellationGatewayService(paymentGateway);
    }

    private Payment cancelingPayment() {
        Payment payment = Payment.ready(1L, 1L, "order-1", 10000L, PaymentProvider.TOSS);
        payment.confirming("payment-key");
        payment.approve("payment-key");
        payment.canceling(PaymentCancellationType.USER_REFUND);
        return payment;
    }

    private PaymentCancelResult cancelResult(PaymentGatewayStatus status) {
        return new PaymentCancelResult("payment-key", "order-1", 10000L, status);
    }

    private PaymentLookupResult lookupResult(PaymentGatewayStatus status) {
        return new PaymentLookupResult("payment-key", "order-1", 10000L, status);
    }

    private PaymentGatewayUncertainException timeout() {
        return new PaymentGatewayUncertainException(
                "Toss cancel result is uncertain.", new IllegalStateException("read timeout"));
    }
}
