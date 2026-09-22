package com.eventticketing.admin.service;

import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.global.exception.BusinessException;

import com.eventticketing.admin.dto.payment.PaymentManualActionResponse;
import com.eventticketing.admin.dto.payment.PaymentManualActionResponse.ManualActionOutcome;
import com.eventticketing.core.payment.Payment;
import com.eventticketing.core.payment.PaymentCancellationGatewayService;
import com.eventticketing.core.payment.PaymentCancellationType;
import com.eventticketing.core.payment.PaymentMetrics;
import com.eventticketing.core.payment.PaymentRepository;
import com.eventticketing.core.payment.PaymentReservationFinalizer;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.core.payment.PaymentTransactionService;
import com.eventticketing.core.payment.failure.PaymentFailureType;
import com.eventticketing.core.payment.gateway.PaymentGateway;
import com.eventticketing.core.payment.gateway.PaymentLookupResult;
import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.core.reservation.ReservationRepository;
import com.eventticketing.core.reservation.ReservationStatus;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 자동 복구에서 이탈해 사람 개입을 기다리는(manualReviewRequired) 결제를 운영자가 종결하는
 * 관리자 전용 액션. 스케줄러 복구와 달리 백오프·재시도 예약을 하지 않고, 실패하면 실패 이력만
 * 남긴 채 수동 검토 상태를 유지해 운영자가 다음 액션을 선택하게 한다.
 *
 * <p>상태 전이는 전부 core의 전이 서비스(비관적 락 + 상태 기계)를 거친다. 여기서는 조합만 한다.
 * PG 호출은 트랜잭션 밖에서 실행되고, 각 전이는 REQUIRES_NEW로 즉시 커밋되므로 중간에 프로세스가
 * 죽어도 재실행 또는 기존 복구 흐름(resume-cancel)으로 이어받을 수 있다.
 */
@Service
@RequiredArgsConstructor
public class PaymentManualActionService {

    private static final Logger log = LoggerFactory.getLogger(PaymentManualActionService.class);

    static final String MANUAL_REFUND_CANCEL_REASON = "Manual refund by operator.";

    private final PaymentRepository paymentRepository;
    private final ReservationRepository reservationRepository;
    private final PaymentGateway paymentGateway;
    private final PaymentCancellationGatewayService paymentCancellationGatewayService;
    private final PaymentReservationFinalizer paymentReservationFinalizer;
    private final PaymentTransactionService paymentTransactionService;
    private final PaymentMetrics paymentMetrics;

    /**
     * CONFIRMING에서 이탈한 결제를 PG 조회 결과 기준으로 종결한다.
     * PG 승인 완료면 승인·예약 확정까지, 승인 실패/없음이면 승인 실패 처리와 예약 HOLD 복원까지
     * 진행하고, 결과가 불명확하면 아무 상태도 바꾸지 않는다.
     */
    public PaymentManualActionResponse syncConfirming(Long paymentId) {
        Payment payment = loadPayment(paymentId);
        PaymentStatus before = payment.getStatus();
        if (before != PaymentStatus.CONFIRMING || !payment.isManualReviewRequired()) {
            throw new IllegalArgumentException(
                    "Only manual review required CONFIRMING payment can be synced with gateway.");
        }
        if (payment.getPaymentKey() == null || payment.getPaymentKey().isBlank()) {
            throw new IllegalStateException("Confirming payment key is required.");
        }

        PaymentLookupResult lookupResult;
        try {
            lookupResult = paymentGateway.getPayment(payment.getPaymentKey());
        } catch (RuntimeException exception) {
            log.warn("Manual sync lookup failed for payment {} (reservation {}).",
                    payment.getId(), payment.getReservationId(), exception);
            return response(payment, "sync-confirming", before, before, ManualActionOutcome.PG_UNCERTAIN);
        }

        if (lookupResult.isApproved()) {
            validateLookupResult(payment, lookupResult);
            paymentTransactionService.markApproved(
                    payment.getId(), lookupResult.paymentKey(), lookupResult.methodDetails());
            try {
                paymentReservationFinalizer.finalizeApprovedPayment(payment.getId());
            } catch (RuntimeException exception) {
                // 승인 반영까지는 끝났다. 확정 실패만 남았으므로 retry-finalize로 이어갈 수 있다.
                log.warn("Manual sync finalize failed for payment {} (reservation {}).",
                        payment.getId(), payment.getReservationId(), exception);
                paymentTransactionService.recordFailure(
                        payment.getId(), PaymentFailureType.RECOVERY_FAILED, exception);
                return response(payment, "sync-confirming", before,
                        PaymentStatus.APPROVED, ManualActionOutcome.FINALIZE_FAILED);
            }
            registerSuccess(payment.getId(), before);
            return response(payment, "sync-confirming", before,
                    PaymentStatus.APPROVED, ManualActionOutcome.COMPLETED);
        }

        if (lookupResult.isFailedOrNotFound()) {
            // 스케줄러의 failConfirming과 같은 순서: 전이(HOLD 복원) 뒤 실패 이력 기록.
            RuntimeException cause =
                    new BusinessException(ErrorCode.PAYMENT_GATEWAY_NOT_APPROVED, "Confirming payment was not approved by gateway.");
            paymentReservationFinalizer.releaseConfirmFailed(payment.getId());
            paymentTransactionService.recordFailure(
                    payment.getId(), PaymentFailureType.CONFIRM_FAILED, cause);
            registerSuccess(payment.getId(), before);
            return response(payment, "sync-confirming", before,
                    PaymentStatus.CONFIRM_FAILED, ManualActionOutcome.COMPLETED);
        }

        return response(payment, "sync-confirming", before, before, ManualActionOutcome.PG_UNCERTAIN);
    }

    /**
     * APPROVED에서 이탈한 결제의 예약 확정을 한 번 재시도한다. 실패해도 백오프를 걸지 않고
     * 수동 검토 상태를 유지한 채 실패 이력만 남긴다. 운영자는 결과를 보고 재시도 또는
     * 수동 환불을 선택한다.
     */
    public PaymentManualActionResponse retryFinalize(Long paymentId) {
        Payment payment = loadPayment(paymentId);
        PaymentStatus before = payment.getStatus();
        if (before != PaymentStatus.APPROVED || !payment.isManualReviewRequired()) {
            throw new IllegalArgumentException(
                    "Only manual review required APPROVED payment can retry finalize.");
        }
        ReservationStatus reservationStatus = reservationStatus(payment);
        if (reservationStatus != ReservationStatus.PAYMENT_PENDING) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_INVALID, "Approved payment reservation is not payment pending.");
        }

        try {
            paymentReservationFinalizer.finalizeApprovedPayment(payment.getId());
        } catch (RuntimeException exception) {
            log.warn("Manual finalize retry failed for payment {} (reservation {}).",
                    payment.getId(), payment.getReservationId(), exception);
            paymentTransactionService.recordFailure(
                    payment.getId(), PaymentFailureType.RECOVERY_FAILED, exception);
            return response(payment, "retry-finalize", before, before, ManualActionOutcome.FINALIZE_FAILED);
        }
        registerSuccess(payment.getId(), before);
        return response(payment, "retry-finalize", before,
                PaymentStatus.APPROVED, ManualActionOutcome.COMPLETED);
    }

    /**
     * 예약을 확정할 수 없다고 운영자가 판단한 결제를 보상 취소로 종결한다. 최초 취소 시 만든
     * 고정 멱등키를 재사용하므로 중복 실행해도 PG에는 같은 취소 요청이다. PG 취소가 실패하면
     * CANCEL_FAILED로 남기고 기존 resume-cancel 운영 흐름에 접속한다.
     */
    public PaymentManualActionResponse manualRefund(Long paymentId) {
        Payment payment = loadPayment(paymentId);
        PaymentStatus before = payment.getStatus();

        // 이미 완료된 수동 환불의 재요청은 기존 결과로 멱등 응답한다.
        if (before == PaymentStatus.CANCELED
                && payment.getCancellationType() == PaymentCancellationType.FULFILLMENT_COMPENSATION) {
            return response(payment, "manual-refund", before,
                    PaymentStatus.CANCELED, ManualActionOutcome.COMPLETED);
        }

        validateManualRefundTarget(payment, before);

        ReservationStatus reservationStatus = reservationStatus(payment);
        if (reservationStatus == ReservationStatus.RESERVED) {
            // 확정된 예약의 환불은 좌석 해제 정책이 다른 일반 환불 API가 담당한다.
            throw new IllegalStateException(
                    "Reserved reservation must be refunded through the user refund API.");
        }

        Payment cancelingPayment = before == PaymentStatus.CANCELING
                ? payment
                : paymentTransactionService.markCanceling(
                        payment.getId(), PaymentCancellationType.FULFILLMENT_COMPENSATION);

        try {
            paymentCancellationGatewayService.cancel(cancelingPayment, MANUAL_REFUND_CANCEL_REASON);
        } catch (RuntimeException exception) {
            log.warn("Manual refund PG cancel failed for payment {} (reservation {}).",
                    payment.getId(), payment.getReservationId(), exception);
            markCancelFailed(payment);
            paymentTransactionService.recordFailure(
                    payment.getId(), PaymentFailureType.CANCEL_FAILED, exception);
            return response(payment, "manual-refund", before,
                    PaymentStatus.CANCEL_FAILED, ManualActionOutcome.CANCEL_FAILED);
        }

        try {
            paymentReservationFinalizer.finalizeFulfillmentCompensation(payment.getId());
        } catch (RuntimeException exception) {
            // PG 취소는 끝났다. 로컬 마무리만 남았으므로 CANCELING 상태로 재실행할 수 있다.
            log.warn("Manual refund finalize failed for payment {} (reservation {}).",
                    payment.getId(), payment.getReservationId(), exception);
            paymentTransactionService.recordFailure(
                    payment.getId(), PaymentFailureType.RECOVERY_FAILED, exception);
            return response(payment, "manual-refund", before,
                    PaymentStatus.CANCELING, ManualActionOutcome.FINALIZE_FAILED);
        }

        paymentMetrics.compensated("manual");
        registerSuccess(payment.getId(), before);
        return response(payment, "manual-refund", before,
                PaymentStatus.CANCELED, ManualActionOutcome.COMPLETED);
    }

    private void validateManualRefundTarget(Payment payment, PaymentStatus status) {
        boolean resumableCanceling = status == PaymentStatus.CANCELING
                && payment.getCancellationType() == PaymentCancellationType.FULFILLMENT_COMPENSATION;
        boolean allowedStatus = status == PaymentStatus.APPROVED
                || resumableCanceling;
        if (!payment.isManualReviewRequired() || !allowedStatus) {
            throw new IllegalArgumentException(
                    "Only manual review required APPROVED or compensating CANCELING payment can be manually refunded.");
        }
    }

    private void markCancelFailed(Payment payment) {
        try {
            paymentTransactionService.markCancelFailed(payment.getId());
        } catch (RuntimeException markException) {
            log.warn("Failed to mark payment {} as cancel failed.", payment.getId(), markException);
        }
    }

    private void validateLookupResult(Payment payment, PaymentLookupResult result) {
        if (result == null
                || !payment.getPaymentKey().equals(result.paymentKey())
                || !payment.getOrderId().equals(result.orderId())
                || !payment.getAmount().equals(result.amount())) {
            throw new BusinessException(ErrorCode.PAYMENT_LOOKUP_MISMATCH, "Payment lookup result does not match.");
        }
    }

    private void registerSuccess(Long paymentId, PaymentStatus beforeStatus) {
        paymentTransactionService.registerRecoverySuccess(paymentId);
        paymentMetrics.recovered(beforeStatus);
    }

    private Payment loadPayment(Long paymentId) {
        return paymentRepository.findById(paymentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_NOT_FOUND, "Payment not found."));
    }

    private ReservationStatus reservationStatus(Payment payment) {
        return reservationRepository.findById(payment.getReservationId())
                .map(Reservation::getStatus)
                .orElse(null);
    }

    private PaymentManualActionResponse response(
            Payment payment,
            String action,
            PaymentStatus before,
            PaymentStatus after,
            ManualActionOutcome outcome
    ) {
        return new PaymentManualActionResponse(
                payment.getId(), action, before, after, reservationStatus(payment), outcome);
    }
}
