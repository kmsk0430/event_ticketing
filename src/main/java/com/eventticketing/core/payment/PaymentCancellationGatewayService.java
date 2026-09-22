package com.eventticketing.core.payment;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.core.payment.gateway.PaymentCancelResult;
import com.eventticketing.core.payment.gateway.PaymentGateway;
import com.eventticketing.core.payment.gateway.PaymentGatewayUncertainException;
import com.eventticketing.core.payment.gateway.PaymentGatewayStatus;
import com.eventticketing.core.payment.gateway.PaymentLookupResult;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 일반 환불·보상 취소·복구 취소가 공유하는 PG 취소 및 결과 대조 경로.
 */
@Service
@RequiredArgsConstructor
public class PaymentCancellationGatewayService {

    private final PaymentGateway paymentGateway;

    public void cancel(Payment payment, String cancelReason) {
        try {
            cancelAndValidate(payment, cancelReason);
        } catch (PaymentGatewayUncertainException uncertainException) {
            reconcileAfterUncertainCancel(payment, cancelReason, uncertainException);
        }
    }

    private void reconcileAfterUncertainCancel(
            Payment payment,
            String cancelReason,
            PaymentGatewayUncertainException originalException
    ) {
        PaymentLookupResult lookupResult;
        try {
            lookupResult = paymentGateway.getPayment(payment.getPaymentKey());
        } catch (RuntimeException lookupException) {
            originalException.addSuppressed(lookupException);
            throw originalException;
        }

        validateLookupIdentity(payment, lookupResult);
        if (lookupResult.isCanceled()) {
            return;
        }
        if (lookupResult.isApproved()) {
            // 조회 시점에 아직 승인 상태라면 최초 요청과 같은 멱등키로 취소 결과를 다시 받는다.
            cancelAndValidate(payment, cancelReason);
            return;
        }

        throw originalException;
    }

    private void cancelAndValidate(Payment payment, String cancelReason) {
        PaymentCancelResult result = paymentGateway.cancel(
                payment.getPaymentKey(),
                cancelReason,
                payment.getCancellationIdempotencyKey()
        );
        if (result == null
                || !payment.getPaymentKey().equals(result.paymentKey())
                || !payment.getOrderId().equals(result.orderId())
                || !payment.getAmount().equals(result.totalAmount())
                || result.status() != PaymentGatewayStatus.CANCELED) {
            throw new BusinessException(ErrorCode.PAYMENT_CANCEL_MISMATCH);
        }
    }

    private void validateLookupIdentity(Payment payment, PaymentLookupResult result) {
        if (result == null
                || !payment.getPaymentKey().equals(result.paymentKey())
                || !payment.getOrderId().equals(result.orderId())
                || !payment.getAmount().equals(result.amount())) {
            throw new BusinessException(ErrorCode.PAYMENT_LOOKUP_MISMATCH);
        }
    }
}
