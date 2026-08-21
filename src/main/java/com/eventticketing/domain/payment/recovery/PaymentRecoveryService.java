package com.eventticketing.domain.payment.recovery;

import com.eventticketing.domain.payment.Payment;
import com.eventticketing.domain.payment.PaymentCancellationType;
import com.eventticketing.domain.payment.PaymentFailureClassifier;
import com.eventticketing.domain.payment.PaymentMetrics;
import com.eventticketing.domain.payment.PaymentCancellationGatewayService;
import com.eventticketing.domain.payment.PaymentRepository;
import com.eventticketing.domain.payment.PaymentReservationFinalizer;
import com.eventticketing.domain.payment.PaymentTransactionService;
import com.eventticketing.domain.payment.PaymentStatus;
import com.eventticketing.domain.payment.failure.PaymentFailureRepository;
import com.eventticketing.domain.payment.failure.PaymentFailureType;
import com.eventticketing.domain.payment.gateway.PaymentGateway;
import com.eventticketing.domain.payment.gateway.PaymentLookupResult;
import com.eventticketing.domain.payment.gateway.PaymentGatewayUncertainException;
import com.eventticketing.domain.payment.gateway.PaymentGatewayStatus;
import com.eventticketing.domain.reservation.Reservation;
import com.eventticketing.domain.reservation.ReservationRepository;
import com.eventticketing.domain.reservation.ReservationStatus;
import com.eventticketing.dto.payment.PaymentFailureResponse;
import com.eventticketing.dto.payment.PaymentGatewayComparisonResponse;
import com.eventticketing.dto.payment.PaymentGatewayComparisonResponse.GatewayComparison;
import com.eventticketing.dto.payment.PaymentGatewayComparisonResponse.GatewayLookupOutcome;
import com.eventticketing.dto.payment.PaymentGatewayComparisonResponse.GatewaySnapshot;
import com.eventticketing.dto.payment.PaymentRecoveryTargetResponse;
import com.eventticketing.global.response.PageResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * CANCELING에 멈춘 결제를 마무리하는 복구 로직. 스케줄러(자동)와 운영 API(수동) 양쪽에서 호출한다.
 *
 * <p>CANCELING은 PG 취소 진행 상태일 뿐 취소 목적을 설명하지 못한다. 사용자 환불과 예약 확정 실패
 * 보상 취소는 PG 취소는 같지만 로컬 예약/좌석 후처리가 다르므로, {@code cancellationType}을 기준으로
 * 목적별 마무리 로직을 분기한다.
 *
 * <p>반대로 PG 취소 호출 "자체"가 반복 실패한 건은 CANCEL_FAILED로 남겨 자동 재시도에서 제외한다.
 * 운영자가 PG 상태를 확인한 뒤 명시적으로 재개하면 기존 취소 멱등키를 그대로 사용한다.
 *
 * <p>주의: CANCELING은 gateway.cancel "이전"에 찍히므로 PG 취소가 실제로 됐는지 알 수 없다.
 * 그래서 같은 Idempotency-Key로 gateway.cancel을 재호출한 뒤 마무리한다.
 */
@Service
@RequiredArgsConstructor
public class PaymentRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(PaymentRecoveryService.class);

    private static final int RECOVERY_BATCH_SIZE = 100;
    private static final String RECOVERY_CANCEL_REASON = "Payment cancellation recovery.";
    private static final String APPROVED_COMPENSATION_CANCEL_REASON = "Approved payment recovery compensation.";

    // 재시도 제어(백오프·상한). 상한 도달 시 CANCELING은 CANCEL_FAILED로, CONFIRMING/APPROVED는 사람 개입 대기로 이탈한다.
    private static final int MAX_RECOVERY_ATTEMPTS = 5;
    private static final Duration RECOVERY_BACKOFF_BASE = Duration.ofMinutes(1);
    private static final Duration RECOVERY_BACKOFF_MAX = Duration.ofMinutes(15);
    private static final Duration RECOVERY_LEASE_DURATION = Duration.ofSeconds(30);

    private final PaymentRepository paymentRepository;
    private final ReservationRepository reservationRepository;
    private final PaymentGateway paymentGateway;
    private final PaymentCancellationGatewayService paymentCancellationGatewayService;
    private final PaymentReservationFinalizer paymentReservationFinalizer;
    private final PaymentTransactionService paymentTransactionService;
    private final PaymentFailureRepository paymentFailureRepository;
    private final PaymentMetrics paymentMetrics;

    /**
     * PG 승인 결과가 불명확한 채 CONFIRMING에 멈춘 결제를 PG 조회로 복구한다.
     */
    public PaymentRecoveryResult recoverStuckConfirmings(Duration minAge) {
        List<PaymentRecoveryClaim> stuck = claimRecoverable(PaymentStatus.CONFIRMING, minAge);

        int recovered = 0;
        int failed = 0;
        for (PaymentRecoveryClaim claim : stuck) {
            Payment payment = claim.payment();
            try {
                if (payment.getPaymentKey() == null || payment.getPaymentKey().isBlank()) {
                    throw new IllegalStateException("Confirming payment key is required.");
                }

                PaymentLookupResult lookupResult = paymentGateway.getPayment(payment.getPaymentKey());
                if (lookupResult.isApproved()) {
                    recoverApprovedConfirming(payment, lookupResult);
                    markRecovered(payment, claim.token());
                    recovered++;
                    continue;
                }

                if (lookupResult.isFailedOrNotFound()) {
                    failConfirming(payment);
                    markRecovered(payment, claim.token());
                    recovered++;
                    continue;
                }

                // 승인 여부 불명확: 상태를 유지하고 백오프 후 재시도한다.
                paymentTransactionService.recordFailure(
                        payment.getId(),
                        PaymentFailureType.GATEWAY_UNCERTAIN,
                        new PaymentGatewayUncertainException(
                                "Payment gateway lookup status is uncertain: " + lookupResult.status(), null)
                );
                scheduleBackoff(payment, claim.token());
                failed++;
            } catch (RuntimeException exception) {
                log.warn("Failed to recover confirming payment {} (reservation {}).",
                        payment.getId(), payment.getReservationId(), exception);
                if (exception instanceof PaymentGatewayUncertainException) {
                    paymentTransactionService.recordFailure(
                            payment.getId(), PaymentFailureType.GATEWAY_UNCERTAIN, exception);
                } else {
                    recordRecoveryFailure(payment, exception);
                }
                scheduleBackoff(payment, claim.token());
                failed++;
            }
        }

        return new PaymentRecoveryResult(stuck.size(), recovered, failed);
    }

    /**
     * @param minAge 이보다 오래 CANCELING에 머문 건만 처리한다. 진행 중인 정상 환불을 잘못 건드리지
     *               않도록 스케줄러와 운영 API 모두 양수 값을 권장한다.
     */
    public PaymentRecoveryResult recoverStuckCancelations(Duration minAge) {
        List<PaymentRecoveryClaim> stuck = claimRecoverable(PaymentStatus.CANCELING, minAge);

        int recovered = 0;
        int failed = 0;
        for (PaymentRecoveryClaim claim : stuck) {
            Payment payment = claim.payment();
            try {
                recoverCancelation(payment);
                markRecovered(payment, claim.token());
                recovered++;
            } catch (RuntimeException exception) {
                // 한 건 실패가 배치 전체를 막지 않도록 격리한다. 백오프 후 재시도하고, 상한 초과 시 CANCEL_FAILED로 이탈한다.
                log.warn("Failed to recover canceling payment {} (reservation {}).",
                        payment.getId(), payment.getReservationId(), exception);
                scheduleBackoff(payment, claim.token());
                failed++;
            }
        }

        return new PaymentRecoveryResult(stuck.size(), recovered, failed);
    }

    /**
     * 구버전의 분리된 상태 전이 사이에서 프로세스가 종료되어 FULFILLMENT_FAILED에 남은 결제를
     * 보상 취소 흐름으로 편입한다. 현재 신규 흐름은 실패 기록과 CANCELING 전이를 한 트랜잭션으로 묶는다.
     */
    public PaymentRecoveryResult recoverStuckFulfillmentFailures(Duration minAge) {
        List<PaymentRecoveryClaim> stuck = claimRecoverable(PaymentStatus.FULFILLMENT_FAILED, minAge);

        int recovered = 0;
        int failed = 0;
        for (PaymentRecoveryClaim claim : stuck) {
            Payment payment = claim.payment();
            try {
                Payment cancelingPayment = paymentTransactionService.markCanceling(
                        payment.getId(), PaymentCancellationType.FULFILLMENT_COMPENSATION);
                recoverCancelation(cancelingPayment);
                markRecovered(cancelingPayment, claim.token());
                recovered++;
            } catch (RuntimeException exception) {
                log.warn("Failed to recover fulfillment failed payment {} (reservation {}).",
                        payment.getId(), payment.getReservationId(), exception);
                scheduleBackoff(payment, claim.token());
                failed++;
            }
        }

        return new PaymentRecoveryResult(stuck.size(), recovered, failed);
    }

    /**
     * 운영자가 확인한 CANCEL_FAILED 한 건을 기존 취소 멱등키로 다시 시작한다.
     * 키가 없는 구버전 데이터는 PG 결과를 먼저 대조해야 하므로 안전하게 거절한다.
     */
    public PaymentRecoveryResult resumeCancelFailed(Long paymentId) {
        Payment payment = paymentTransactionService.resumeCancelFailed(paymentId);
        try {
            recoverCancelation(payment);
            markRecovered(payment);
            return new PaymentRecoveryResult(1, 1, 0);
        } catch (RuntimeException exception) {
            log.warn("Failed to resume cancel failed payment {} (reservation {}).",
                    payment.getId(), payment.getReservationId(), exception);
            scheduleBackoff(payment);
            return new PaymentRecoveryResult(1, 0, 1);
        }
    }

    /**
     * PG 승인은 완료됐지만 예약 확정 트랜잭션 전후로 프로세스가 종료된 APPROVED 결제를 복구한다.
     */
    public PaymentRecoveryResult recoverStuckApprovals(Duration minAge) {
        List<PaymentRecoveryClaim> stuck = claimRecoverableApproved(minAge);

        int recovered = 0;
        int failed = 0;
        for (PaymentRecoveryClaim claim : stuck) {
            Payment payment = claim.payment();
            try {
                paymentReservationFinalizer.finalizeApprovedPayment(payment.getId());
                markRecovered(payment, claim.token());
                recovered++;
            } catch (RuntimeException exception) {
                // 즉시 confirm 경로와 같은 분류기를 쓴다. 두 경로가 어긋나면 같은 예외를 한쪽은
                // 보상 취소로, 다른 쪽은 재시도로 처리하게 된다.
                if (PaymentFailureClassifier.isTransient(exception)) {
                    log.warn("Transient failure while recovering approved payment {} (reservation {}).",
                            payment.getId(), payment.getReservationId(), exception);
                    recordRecoveryFailure(payment, exception);
                    scheduleBackoff(payment, claim.token());
                    failed++;
                    continue;
                }

                try {
                    compensateApprovedPayment(payment, exception);
                    markRecovered(payment, claim.token());
                    recovered++;
                } catch (RuntimeException compensationException) {
                    log.warn("Failed to recover approved payment {} (reservation {}).",
                            payment.getId(), payment.getReservationId(), compensationException);
                    scheduleBackoff(payment, claim.token());
                    failed++;
                }
            }
        }

        return new PaymentRecoveryResult(stuck.size(), recovered, failed);
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentRecoveryTargetResponse> getStuckPayments(
            PaymentStatus status,
            Duration minAge,
            Pageable pageable
    ) {
        validateRecoveryTargetStatus(status);
        LocalDateTime cutoff = LocalDateTime.now().minus(minAge);
        Page<Payment> payments = status == PaymentStatus.APPROVED
                ? paymentRepository.findApprovedRecoveryTargets(ReservationStatus.PAYMENT_PENDING, cutoff, pageable)
                : paymentRepository.findAllByStatusAndUpdatedAtBeforeOrderByUpdatedAtAsc(status, cutoff, pageable);
        return PageResponse.from(payments.map(PaymentRecoveryTargetResponse::from));
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentRecoveryTargetResponse> getManualReviewPayments(Pageable pageable) {
        return PageResponse.from(paymentRepository.findAllByManualReviewRequiredTrue(pageable)
                .map(PaymentRecoveryTargetResponse::from));
    }

    /**
     * 자동 복구에서 이탈한 결제(manualReviewRequired)와 CANCEL_FAILED 결제의 로컬 상태를
     * PG 조회 결과와 대조한다. 조회 전용이며 결제·예약 상태를 바꾸지 않는다.
     *
     * <p>PG 조회(read timeout 5초) 동안 DB 커넥션을 점유하지 않도록 트랜잭션을 걸지 않고,
     * 로컬 스냅샷을 먼저 읽은 뒤 PG를 호출한다. PG 조회가 실패해도 오류로 끝내지 않고
     * {@code lookupOutcome}으로 구분해 로컬 상태는 항상 응답한다. 장애 상황 파악용 화면이
     * PG 장애에 같이 죽으면 안 되기 때문이다.
     */
    public PaymentGatewayComparisonResponse compareWithGateway(Long paymentId) {
        Payment payment = paymentRepository.findOneById(paymentId)
                .orElseThrow(() -> new IllegalArgumentException("Payment not found."));
        validateGatewayComparisonTarget(payment);

        ReservationStatus reservationStatus = reservationRepository.findById(payment.getReservationId())
                .map(Reservation::getStatus)
                .orElse(null);
        List<PaymentFailureResponse> unresolvedFailures = paymentFailureRepository
                .findTop10ByPaymentIdAndResolvedFalseOrderByCreatedAtDesc(payment.getId())
                .stream()
                .map(PaymentFailureResponse::from)
                .toList();

        return buildComparison(payment, reservationStatus, unresolvedFailures);
    }

    private PaymentGatewayComparisonResponse buildComparison(
            Payment payment,
            ReservationStatus reservationStatus,
            List<PaymentFailureResponse> unresolvedFailures
    ) {
        PaymentRecoveryTargetResponse local = PaymentRecoveryTargetResponse.from(payment);

        if (payment.getPaymentKey() == null || payment.getPaymentKey().isBlank()) {
            return new PaymentGatewayComparisonResponse(
                    local, reservationStatus, unresolvedFailures,
                    GatewayLookupOutcome.PAYMENT_KEY_MISSING, null, null);
        }

        PaymentLookupResult lookupResult;
        try {
            lookupResult = paymentGateway.getPayment(payment.getPaymentKey());
        } catch (RuntimeException exception) {
            log.warn("Failed to look up payment {} (reservation {}) from gateway for comparison.",
                    payment.getId(), payment.getReservationId(), exception);
            return new PaymentGatewayComparisonResponse(
                    local, reservationStatus, unresolvedFailures,
                    GatewayLookupOutcome.LOOKUP_UNCERTAIN, null, null);
        }

        if (lookupResult.status() == PaymentGatewayStatus.NOT_FOUND) {
            return new PaymentGatewayComparisonResponse(
                    local, reservationStatus, unresolvedFailures,
                    GatewayLookupOutcome.NOT_FOUND, GatewaySnapshot.from(lookupResult), null);
        }

        GatewayComparison comparison = new GatewayComparison(
                Objects.equals(payment.getPaymentKey(), lookupResult.paymentKey()),
                Objects.equals(payment.getOrderId(), lookupResult.orderId()),
                Objects.equals(payment.getAmount(), lookupResult.amount())
        );
        return new PaymentGatewayComparisonResponse(
                local, reservationStatus, unresolvedFailures,
                GatewayLookupOutcome.FOUND, GatewaySnapshot.from(lookupResult), comparison);
    }

    /**
     * 정상 진행 중인 결제를 운영자가 습관적으로 PG 대조하는 것을 막는다. 대조가 필요한 상태는
     * 사람 개입 대기(manualReviewRequired)와 PG 확인 후 재개가 전제인 CANCEL_FAILED 두 가지다.
     */
    private void validateGatewayComparisonTarget(Payment payment) {
        if (!payment.isManualReviewRequired() && payment.getStatus() != PaymentStatus.CANCEL_FAILED) {
            throw new IllegalArgumentException(
                    "Only manual review required or CANCEL_FAILED payment can be compared with gateway.");
        }
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentFailureResponse> getFailures(Boolean resolved, Pageable pageable) {
        if (resolved == null) {
            return PageResponse.from(paymentFailureRepository.findAllByOrderByCreatedAtDesc(pageable)
                    .map(PaymentFailureResponse::from));
        }

        return PageResponse.from(paymentFailureRepository.findAllByResolvedOrderByCreatedAtDesc(resolved, pageable)
                .map(PaymentFailureResponse::from));
    }

    private void recoverCancelation(Payment payment) {
        try {
            paymentCancellationGatewayService.cancel(payment, RECOVERY_CANCEL_REASON);
        } catch (RuntimeException exception) {
            PaymentFailureType failureType = exception instanceof PaymentGatewayUncertainException
                    ? PaymentFailureType.GATEWAY_UNCERTAIN
                    : PaymentFailureType.CANCEL_FAILED;
            paymentTransactionService.recordFailure(payment.getId(), failureType, exception);
            throw exception;
        }

        try {
            finalizeByCancellationType(payment);
        } catch (RuntimeException exception) {
            recordRecoveryFailure(payment, exception);
            throw exception;
        }
    }

    private void finalizeByCancellationType(Payment payment) {
        if (payment.getCancellationType() == PaymentCancellationType.USER_REFUND) {
            paymentReservationFinalizer.finalizeRefund(payment.getId());
            return;
        }
        if (payment.getCancellationType() == PaymentCancellationType.FULFILLMENT_COMPENSATION) {
            paymentReservationFinalizer.finalizeFulfillmentCompensation(payment.getId());
            return;
        }
        throw new IllegalStateException("Payment cancellation type is required.");
    }

    private void recoverApprovedConfirming(Payment payment, PaymentLookupResult lookupResult) {
        validateLookupResult(payment, lookupResult);
        paymentTransactionService.markApproved(payment.getId(), lookupResult.paymentKey(), lookupResult.methodDetails());
        try {
            paymentReservationFinalizer.finalizeApprovedPayment(payment.getId());
        } catch (RuntimeException exception) {
            // 일시적 실패는 그대로 올려 호출자가 백오프 재시도로 처리하게 한다.
            if (PaymentFailureClassifier.isTransient(exception)) {
                throw exception;
            }
            compensateApprovedPayment(payment, exception);
        }
    }

    private void failConfirming(Payment payment) {
        RuntimeException cause = new IllegalStateException("Confirming payment was not approved by gateway.");
        // 결제 CONFIRM_FAILED + 예약 HOLD 복원을 한 트랜잭션으로 묶는다. recordFailure는 전이 뒤에 두어
        // (전이가 커밋되면 더는 CONFIRMING이 아니라 재선택되지 않으므로) 재시도 시 이력 중복을 피한다.
        paymentReservationFinalizer.releaseConfirmFailed(payment.getId());
        paymentTransactionService.recordFailure(payment.getId(), PaymentFailureType.CONFIRM_FAILED, cause);
    }

    private void compensateApprovedPayment(Payment payment, RuntimeException cause) {
        paymentMetrics.compensated("recovery");
        Payment cancelingPayment = paymentTransactionService
                .markFulfillmentFailedAndCanceling(payment.getId());
        paymentTransactionService.recordFailure(payment.getId(), PaymentFailureType.FULFILLMENT_FAILED, cause);
        try {
            paymentCancellationGatewayService.cancel(
                    cancelingPayment, APPROVED_COMPENSATION_CANCEL_REASON);
        } catch (RuntimeException exception) {
            recordCancelFailure(payment, exception);
            throw exception;
        }
        try {
            paymentReservationFinalizer.finalizeFulfillmentCompensation(payment.getId());
        } catch (RuntimeException exception) {
            recordRecoveryFailure(payment, exception);
            throw exception;
        }
    }

    private void validateLookupResult(Payment payment, PaymentLookupResult result) {
        if (result == null
                || !payment.getPaymentKey().equals(result.paymentKey())
                || !payment.getOrderId().equals(result.orderId())
                || !payment.getAmount().equals(result.amount())) {
            throw new IllegalStateException("Payment lookup result does not match.");
        }
    }

    private void recordCancelFailure(Payment payment, RuntimeException exception) {
        try {
            paymentTransactionService.markCancelFailed(payment.getId());
        } catch (RuntimeException markException) {
            log.warn("Failed to mark payment {} as cancel failed.", payment.getId(), markException);
        }
        paymentTransactionService.recordFailure(payment.getId(), PaymentFailureType.CANCEL_FAILED, exception);
    }

    private void recordRecoveryFailure(Payment payment, RuntimeException exception) {
        paymentTransactionService.recordFailure(payment.getId(), PaymentFailureType.RECOVERY_FAILED, exception);
    }

    private List<Payment> findRecoverable(PaymentStatus status, Duration minAge) {
        LocalDateTime now = LocalDateTime.now();
        return paymentRepository.findRecoverable(
                status,
                now.minus(minAge),
                now,
                PageRequest.of(0, RECOVERY_BATCH_SIZE)
        );
    }

    private List<PaymentRecoveryClaim> claimRecoverable(PaymentStatus status, Duration minAge) {
        return findRecoverable(status, minAge).stream()
                .map(payment -> claim(payment, status))
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    private List<Payment> findRecoverableApproved(Duration minAge) {
        LocalDateTime now = LocalDateTime.now();
        return paymentRepository.findRecoverableApproved(
                ReservationStatus.PAYMENT_PENDING,
                now.minus(minAge),
                now,
                PageRequest.of(0, RECOVERY_BATCH_SIZE)
        );
    }

    private List<PaymentRecoveryClaim> claimRecoverableApproved(Duration minAge) {
        return findRecoverableApproved(minAge).stream()
                .map(payment -> claim(payment, PaymentStatus.APPROVED))
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    private PaymentRecoveryClaim claim(Payment payment, PaymentStatus expectedStatus) {
        String token = UUID.randomUUID().toString();
        boolean claimed = paymentTransactionService.claimRecovery(
                payment.getId(), expectedStatus, token, RECOVERY_LEASE_DURATION);
        return claimed ? new PaymentRecoveryClaim(payment, token) : null;
    }

    // 복구 1회 실패: 재시도 카운트 증가 + 백오프 예약(상한 초과 시 자동 대상 이탈). 감사 이력은 recordFailure가 따로 남긴다.
    private void scheduleBackoff(Payment payment) {
        boolean exitedAutoRecovery = paymentTransactionService.scheduleRecoveryBackoff(
                payment.getId(),
                MAX_RECOVERY_ATTEMPTS,
                RECOVERY_BACKOFF_BASE,
                RECOVERY_BACKOFF_MAX
        );

        recordRecoveryMetrics(payment, exitedAutoRecovery);
    }

    private void recordRecoveryMetrics(Payment payment, boolean exitedAutoRecovery) {
        paymentMetrics.recoveryFailed(payment.getStatus());
        if (exitedAutoRecovery) {
            // 자동 처리에서 빠졌다. 사람이 봐야 하는 건이므로 알림을 걸 지점이다.
            log.warn("Payment {} (reservation {}) exited auto recovery after {} attempts.",
                    payment.getId(), payment.getReservationId(), MAX_RECOVERY_ATTEMPTS);
            paymentMetrics.exitedAutoRecovery(payment.getStatus());
        }
    }

    private void scheduleBackoff(Payment payment, String recoveryToken) {
        boolean exitedAutoRecovery = paymentTransactionService.scheduleRecoveryBackoff(
                payment.getId(),
                recoveryToken,
                MAX_RECOVERY_ATTEMPTS,
                RECOVERY_BACKOFF_BASE,
                RECOVERY_BACKOFF_MAX
        );
        recordRecoveryMetrics(payment, exitedAutoRecovery);
    }

    // 복구 성공: 재시도 제어 상태 초기화 + 해당 결제 미해결 실패 이력 종결.
    private void markRecovered(Payment payment) {
        paymentTransactionService.registerRecoverySuccess(payment.getId());
        paymentMetrics.recovered(payment.getStatus());
    }

    private void markRecovered(Payment payment, String recoveryToken) {
        paymentTransactionService.registerRecoverySuccess(payment.getId(), recoveryToken);
        paymentMetrics.recovered(payment.getStatus());
    }

    private void validateRecoveryTargetStatus(PaymentStatus status) {
        if (status != PaymentStatus.CANCELING
                && status != PaymentStatus.APPROVED
                && status != PaymentStatus.FULFILLMENT_FAILED
                && status != PaymentStatus.CANCEL_FAILED) {
            throw new IllegalArgumentException(
                    "Only CANCELING, APPROVED, FULFILLMENT_FAILED, or CANCEL_FAILED payment can be queried as recovery target.");
        }
    }
}
