package com.eventticketing.user.service;

import java.time.LocalDateTime;
import java.time.Duration;
import com.eventticketing.core.reservation.ReservationHoldKeyManager;
import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.core.payment.PaymentCancellationType;
import com.eventticketing.core.payment.PaymentFailureClassifier;
import com.eventticketing.core.payment.PaymentProvider;

import com.eventticketing.core.payment.PaymentRefundOperation;

import com.eventticketing.core.payment.Payment;
import com.eventticketing.core.payment.PaymentCancellationGatewayService;
import com.eventticketing.core.payment.PaymentConfirmOperation;
import com.eventticketing.core.payment.PaymentMetrics;
import com.eventticketing.core.payment.PaymentRepository;
import com.eventticketing.core.payment.PaymentReservationFinalizer;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.core.payment.PaymentTransactionService;

import com.eventticketing.core.payment.gateway.PaymentConfirmResult;
import com.eventticketing.core.payment.gateway.PaymentGateway;
import com.eventticketing.core.payment.gateway.PaymentLookupResult;
import com.eventticketing.core.payment.gateway.PaymentGatewayUncertainException;
import com.eventticketing.core.payment.failure.PaymentFailureType;
import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.core.reservation.ReservationRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.core.payment.PaymentConfirmRequest;
import com.eventticketing.user.dto.payment.PaymentReadyRequest;
import com.eventticketing.user.dto.payment.PaymentReadyResponse;
import com.eventticketing.user.dto.payment.PaymentResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private static final int RESERVATION_CONFIRM_MAX_ATTEMPTS = 3;
    private static final long RESERVATION_CONFIRM_RETRY_DELAY_MILLIS = 100L;
    private static final String FULFILLMENT_CANCEL_REASON = "Reservation confirmation failed.";
    private static final String REFUND_CANCEL_REASON = "Customer requested refund.";

    private final PaymentRepository paymentRepository;
    private final ReservationRepository reservationRepository;
    private final PaymentReservationFinalizer paymentReservationFinalizer;
    private final PaymentGateway paymentGateway;
    private final PaymentCancellationGatewayService paymentCancellationGatewayService;
    private final PaymentTransactionService paymentTransactionService;
    private final ScheduleSeatRepository scheduleSeatRepository;
    private final PaymentMetrics paymentMetrics;
    private final EventScheduleRepository eventScheduleRepository;
    private final ReservationHoldKeyManager reservationHoldKeyManager;

    @Value("${payment.toss.client-key:}")
    private String tossClientKey;

    @Value("${payment.toss.success-url:http://localhost:3000/payments/toss/success}")
    private String tossSuccessUrl;

    @Value("${payment.toss.fail-url:http://localhost:3000/payments/toss/fail}")
    private String tossFailUrl;

    @Transactional
    public PaymentReadyResponse ready(Long memberId, PaymentReadyRequest request) {
        Reservation reservation = reservationRepository.findByIdAndMemberIdForUpdate(request.reservationId(), memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESERVATION_NOT_FOUND));
        reservation.validatePayable();
        // 활성 회차·이벤트인지와 판매 마감(시작 시각 경과)을 한 번의 조회로 판정한다.
        LocalDateTime startsAt = eventScheduleRepository.findBookableStartsAtById(reservation.getScheduleId())
                .orElseThrow(() -> new BusinessException(ErrorCode.EVENT_SCHEDULE_NOT_FOUND));
        if (!startsAt.isAfter(LocalDateTime.now())) {
            throw new BusinessException(ErrorCode.EVENT_SCHEDULE_CLOSED);
        }
        long totalAmount = 0;
        for (Long seatId : reservation.getScheduleSeatIds()) {
            ScheduleSeat seat = scheduleSeatRepository.findById(seatId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.SCHEDULE_SEAT_NOT_FOUND));
            totalAmount = Math.addExact(totalAmount, seat.getPrice());
        }

        List<Payment> activePayments = paymentRepository.findAllByReservationIdAndStatusIn(
                reservation.getId(), activePaymentStatuses());
        List<Payment> readyPayments = activePayments.stream()
                .filter(payment -> payment.getStatus() == PaymentStatus.READY)
                .toList();
        boolean progressedPaymentExists = activePayments.stream()
                .anyMatch(payment -> payment.getStatus() != PaymentStatus.READY);

        if (progressedPaymentExists || readyPayments.size() > 1) {
            throw new BusinessException(ErrorCode.PAYMENT_ALREADY_EXISTS);
        }

        if (readyPayments.size() == 1) {
            Payment existingPayment = readyPayments.get(0);
            validateReusableReadyPayment(existingPayment, memberId, totalAmount);
            // 연장은 모든 거절 검사를 통과한 뒤에 한다. 롤백될 요청이 Redis TTL만 늘려 두는 창을 좁힌다.
            extendHold(reservation);
            return readyResponse(existingPayment, reservation);
        }

        extendHold(reservation);
        String orderId = "reservation-%d-%s".formatted(reservation.getId(), UUID.randomUUID());
        Payment payment = Payment.ready(
                memberId,
                reservation.getId(),
                orderId,
                totalAmount,
                PaymentProvider.TOSS
        );
        Payment savedPayment = paymentRepository.save(payment);

        return readyResponse(savedPayment, reservation);
    }

    private List<PaymentStatus> activePaymentStatuses() {
        return List.of(
                PaymentStatus.READY,
                PaymentStatus.CONFIRMING,
                PaymentStatus.APPROVED,
                PaymentStatus.CANCELING,
                PaymentStatus.CANCEL_FAILED
        );
    }

    private void validateReusableReadyPayment(Payment payment, Long memberId, Long currentAmount) {
        if (!payment.getMemberId().equals(memberId)
                || !payment.getAmount().equals(currentAmount)
                || payment.getProvider() != PaymentProvider.TOSS) {
            throw new BusinessException(ErrorCode.PAYMENT_READY_MISMATCH);
        }
    }

    private PaymentReadyResponse readyResponse(Payment payment, Reservation reservation) {
        return PaymentReadyResponse.from(
                payment,
                reservation.getHoldExpiredAt(),
                tossClientKey,
                "Reservation " + reservation.getId(),
                tossSuccessUrl,
                tossFailUrl
        );
    }

    /**
     * 결제 준비 진입 시 선점을 다시 채운다(총 10분 상한). DB 만료 시각이 늘어난 만큼 Redis 선점 키 TTL도 늘린다.
     * 키 연장은 트랜잭션 밖 효과지만, 롤백돼도 키는 만료·취소 경로에서 소유권 확인 후 지워지므로 해가 없다.
     */
    private void extendHold(Reservation reservation) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime extendedTo = reservation.extendHoldForPayment(now);
        Duration ttl = Duration.between(now, extendedTo);
        for (Long seatId : reservation.getScheduleSeatIds()) {
            reservationHoldKeyManager.extendIfOwned(reservation.getScheduleId(), seatId, reservation.getHoldToken(), ttl);
        }
    }

    public PaymentConfirmOutcome confirm(Long memberId, PaymentConfirmRequest request) {
        PaymentConfirmOperation operation = paymentTransactionService.startConfirm(memberId, request);

        if (!operation.gatewayConfirmRequired()) {
            if (operation.payment().getStatus() == PaymentStatus.APPROVED) {
                return finalizeApprovedOperation(operation, operation.payment());
            }
            return recoverAlreadyConfirming(operation);
        }

        PaymentConfirmResult result;
        try {
            result = paymentGateway.confirm(
                    request.paymentKey(),
                    request.orderId(),
                    request.amount()
            );
            validateGatewayResult(request, result);
        } catch (RuntimeException exception) {
            PaymentConfirmOutcome recoveredOutcome = recoverConfirmingAfterGatewayException(operation, exception);
            if (recoveredOutcome != null) {
                return recoveredOutcome;
            }
            throw exception;
        }

        Payment approvedPayment = paymentTransactionService.markApproved(
                operation.paymentId(),
                result.paymentKey(),
                result.methodDetails()
        );

        return finalizeApprovedOperation(operation, approvedPayment);
    }

    public PaymentRefundOutcome refund(Long memberId, Long reservationId) {
        PaymentRefundOperation operation = paymentTransactionService.startRefund(memberId, reservationId);

        if (!operation.gatewayCancelRequired()) {
            if (operation.payment().getStatus() == PaymentStatus.CANCELED) {
                return PaymentRefundOutcome.finalized(operation.payment());
            }
            return PaymentRefundOutcome.pendingRecovery(operation.payment());
        }

        try {
            paymentCancellationGatewayService.cancel(operation.payment(), REFUND_CANCEL_REASON);
        } catch (PaymentGatewayUncertainException exception) {
            paymentTransactionService.recordFailure(
                    operation.paymentId(), PaymentFailureType.GATEWAY_UNCERTAIN, exception);
            return PaymentRefundOutcome.pendingRecovery(operation.payment());
        } catch (RuntimeException exception) {
            paymentTransactionService.markCancelFailed(operation.paymentId());
            paymentTransactionService.recordFailure(operation.paymentId(), PaymentFailureType.CANCEL_FAILED, exception);
            throw exception;
        }

        // PG 취소 성공 후 결제 CANCELED + 예약 REFUNDED + 좌석 AVAILABLE를 단일 트랜잭션으로 마무리한다.
        // 여기서 실패하면 결제는 CANCELING으로 남고, 복구 스케줄러가 멱등 재취소로 마저 처리한다.
        Payment canceledPayment = finalizeRefundWithRetry(operation.paymentId());

        return PaymentRefundOutcome.finalized(canceledPayment);
    }

    private Payment finalizeRefundWithRetry(Long paymentId) {
        return retryOnTransient(() -> paymentReservationFinalizer.finalizeRefund(paymentId));
    }

    private Payment finalizeApprovedPaymentWithRetry(Long paymentId) {
        return retryOnTransient(() -> paymentReservationFinalizer.finalizeApprovedPayment(paymentId));
    }

    private Payment finalizeFulfillmentCompensationWithRetry(Long paymentId) {
        return retryOnTransient(() -> paymentReservationFinalizer.finalizeFulfillmentCompensation(paymentId));
    }

    private PaymentConfirmOutcome finalizeApprovedOperation(
            PaymentConfirmOperation operation,
            Payment approvedPayment
    ) {
        try {
            finalizeApprovedPaymentWithRetry(operation.paymentId());
        } catch (RuntimeException exception) {
            if (PaymentFailureClassifier.isTransient(exception)) {
                log.warn("Transient failure while finalizing approved payment {} (reservation {}). "
                                + "Left as APPROVED for recovery.",
                        operation.paymentId(), approvedPayment.getReservationId(), exception);
                paymentTransactionService.recordFailure(
                        operation.paymentId(), PaymentFailureType.FULFILLMENT_FAILED, exception);
                paymentMetrics.confirmPendingRecovery();
                return PaymentConfirmOutcome.pendingRecovery(approvedPayment);
            }

            Payment cancelingPayment = paymentTransactionService
                    .markCanceling(operation.paymentId(), PaymentCancellationType.FULFILLMENT_COMPENSATION);
            paymentTransactionService.recordFailure(
                    operation.paymentId(), PaymentFailureType.FULFILLMENT_FAILED, exception);
            cancelAfterFulfillmentFailed(cancelingPayment, exception);
            throw exception;
        }

        paymentMetrics.confirmFinalized();
        return PaymentConfirmOutcome.finalized(approvedPayment);
    }

    private PaymentConfirmOutcome recoverAlreadyConfirming(PaymentConfirmOperation operation) {
        PaymentLookupResult lookupResult;
        try {
            lookupResult = paymentGateway.getPayment(operation.paymentKey());
        } catch (RuntimeException exception) {
            return PaymentConfirmOutcome.pendingRecovery(operation.payment());
        }

        if (lookupResult.isApproved()) {
            validateLookupResult(operation, lookupResult);
            Payment approvedPayment = paymentTransactionService.markApproved(
                    operation.paymentId(),
                    lookupResult.paymentKey(),
                    lookupResult.methodDetails()
            );
            return finalizeApprovedOperation(operation, approvedPayment);
        }

        // 첫 confirm 요청이 아직 PG에서 처리 중이면 재요청의 즉시 조회가 NOT_FOUND/실패 상태를
        // 일시적으로 볼 수 있다. 재호출 경로에서는 DONE만 확정하고 나머지는 복구 잡에 맡긴다.
        return PaymentConfirmOutcome.pendingRecovery(operation.payment());
    }

    // 일시적 실패에 한해 짧게 재시도한다. 비즈니스 상태 오류는 재시도하지 않는다.
    private Payment retryOnTransient(Supplier<Payment> action) {
        int attempt = 1;
        while (true) {
            try {
                return action.get();
            } catch (RuntimeException exception) {
                if (!PaymentFailureClassifier.isTransient(exception)
                        || attempt >= RESERVATION_CONFIRM_MAX_ATTEMPTS) {
                    throw exception;
                }
                paymentMetrics.finalizeRetried();
                sleepBeforeRetry(attempt);
                attempt++;
            }
        }
    }

    private void validateGatewayResult(PaymentConfirmRequest request, PaymentConfirmResult result) {
        if (result == null
                || !request.paymentKey().equals(result.paymentKey())
                || !request.orderId().equals(result.orderId())
                || !request.amount().equals(result.amount())) {
            throw new BusinessException(ErrorCode.PAYMENT_CONFIRM_MISMATCH);
        }
    }

    private PaymentConfirmOutcome recoverConfirmingAfterGatewayException(
            PaymentConfirmOperation operation,
            RuntimeException originalException
    ) {
        PaymentLookupResult lookupResult;
        try {
            lookupResult = paymentGateway.getPayment(operation.paymentKey());
        } catch (RuntimeException lookupException) {
            originalException.addSuppressed(lookupException);
            paymentTransactionService.recordFailure(
                    operation.paymentId(), PaymentFailureType.GATEWAY_UNCERTAIN, originalException);
            return PaymentConfirmOutcome.pendingRecovery(operation.payment());
        }

        if (lookupResult.isApproved()) {
            validateLookupResult(operation, lookupResult);
            Payment approvedPayment = paymentTransactionService.markApproved(
                    operation.paymentId(),
                    lookupResult.paymentKey(),
                    lookupResult.methodDetails()
            );
            return finalizeApprovedOperation(operation, approvedPayment);
        }

        if (lookupResult.isFailed()) {
            releaseConfirmFailedAfterGatewayException(operation.paymentId(), originalException);
            paymentTransactionService.recordFailure(
                    operation.paymentId(),
                    PaymentFailureType.CONFIRM_FAILED,
                    originalException
            );
            throw originalException;
        }

        paymentTransactionService.recordFailure(
                operation.paymentId(), PaymentFailureType.GATEWAY_UNCERTAIN, originalException);
        return PaymentConfirmOutcome.pendingRecovery(operation.payment());
    }

    private void validateLookupResult(PaymentConfirmOperation operation, PaymentLookupResult result) {
        if (result == null
                || !operation.paymentKey().equals(result.paymentKey())
                || !operation.orderId().equals(result.orderId())
                || !operation.amount().equals(result.amount())) {
            throw new BusinessException(ErrorCode.PAYMENT_LOOKUP_MISMATCH);
        }
    }

    private void releaseConfirmFailedAfterGatewayException(Long paymentId, RuntimeException originalException) {
        try {
            paymentReservationFinalizer.releaseConfirmFailed(paymentId);
        } catch (RuntimeException releaseException) {
            originalException.addSuppressed(releaseException);
        }
    }

    private void sleepBeforeRetry(int attempt) {
        try {
            Thread.sleep(RESERVATION_CONFIRM_RETRY_DELAY_MILLIS * attempt);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Reservation confirmation retry interrupted.", exception);
        }
    }

    private void cancelAfterFulfillmentFailed(Payment payment, RuntimeException originalException) {
        paymentMetrics.compensated("confirm");
        try {
            paymentCancellationGatewayService.cancel(payment, FULFILLMENT_CANCEL_REASON);
        } catch (PaymentGatewayUncertainException exception) {
            paymentTransactionService.recordFailure(
                    payment.getId(), PaymentFailureType.GATEWAY_UNCERTAIN, exception);
            originalException.addSuppressed(exception);
            return;
        } catch (RuntimeException exception) {
            paymentTransactionService.markCancelFailed(payment.getId());
            paymentTransactionService.recordFailure(payment.getId(), PaymentFailureType.CANCEL_FAILED, exception);
            originalException.addSuppressed(exception);
            return;
        }

        try {
            finalizeFulfillmentCompensationWithRetry(payment.getId());
        } catch (RuntimeException exception) {
            originalException.addSuppressed(exception);
        }
    }

}
