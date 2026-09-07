package com.eventticketing.core.payment.recovery;

import com.eventticketing.core.payment.Payment;
import com.eventticketing.core.payment.PaymentCancellationType;
import com.eventticketing.core.payment.PaymentFailureClassifier;
import com.eventticketing.core.payment.PaymentMetrics;
import com.eventticketing.core.payment.PaymentCancellationGatewayService;
import com.eventticketing.core.payment.PaymentRecoveryClaimLostException;
import com.eventticketing.core.payment.PaymentRepository;
import com.eventticketing.core.payment.PaymentReservationFinalizer;
import com.eventticketing.core.payment.PaymentTransactionService;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.core.payment.failure.PaymentFailureType;
import com.eventticketing.core.payment.gateway.PaymentGateway;
import com.eventticketing.core.payment.gateway.PaymentLookupResult;
import com.eventticketing.core.payment.gateway.PaymentGatewayUncertainException;
import com.eventticketing.core.reservation.ReservationStatus;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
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
    private final PaymentGateway paymentGateway;
    private final PaymentCancellationGatewayService paymentCancellationGatewayService;
    private final PaymentReservationFinalizer paymentReservationFinalizer;
    private final PaymentTransactionService paymentTransactionService;
    private final PaymentMetrics paymentMetrics;

    /**
     * PG 승인 결과가 불명확한 채 CONFIRMING에 멈춘 결제를 PG 조회로 복구한다.
     */
    public PaymentRecoveryResult recoverStuckConfirmings(Duration minAge) {
        return recoverCandidates(
                findRecoverable(PaymentStatus.CONFIRMING, minAge), PaymentStatus.CONFIRMING, minAge,
                this::recoverConfirmingClaim);
    }

    private boolean recoverConfirmingClaim(PaymentRecoveryClaim claim) {
        Payment payment = claim.payment();
        try {
            if (payment.getPaymentKey() == null || payment.getPaymentKey().isBlank()) {
                throw new IllegalStateException("Confirming payment key is required.");
            }

            PaymentLookupResult lookupResult = paymentGateway.getPayment(payment.getPaymentKey());
            if (lookupResult.isApproved()) {
                recoverApprovedConfirming(payment, lookupResult);
                markRecovered(payment, claim.token());
                return true;
            }

            if (lookupResult.isFailedOrNotFound()) {
                failConfirming(payment);
                markRecovered(payment, claim.token());
                return true;
            }

            // 승인 여부 불명확: 상태를 유지하고 백오프 후 재시도한다.
            paymentTransactionService.recordFailure(
                    payment.getId(),
                    PaymentFailureType.GATEWAY_UNCERTAIN,
                    new PaymentGatewayUncertainException(
                            "Payment gateway lookup status is uncertain: " + lookupResult.status(), null)
            );
            scheduleBackoff(payment, claim.token());
            return false;
        } catch (PaymentRecoveryClaimLostException exception) {
            throw exception;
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
            return false;
        }
    }

    /**
     * @param minAge 이보다 오래 CANCELING에 머문 건만 처리한다. 진행 중인 정상 환불을 잘못 건드리지
     *               않도록 스케줄러와 운영 API 모두 양수 값을 권장한다.
     */
    public PaymentRecoveryResult recoverStuckCancelations(Duration minAge) {
        return recoverCandidates(
                findRecoverable(PaymentStatus.CANCELING, minAge), PaymentStatus.CANCELING, minAge,
                this::recoverCancelationClaim);
    }

    private boolean recoverCancelationClaim(PaymentRecoveryClaim claim) {
        Payment payment = claim.payment();
        try {
            recoverCancelation(payment);
            markRecovered(payment, claim.token());
            return true;
        } catch (PaymentRecoveryClaimLostException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            // 한 건 실패가 배치 전체를 막지 않도록 격리한다. 백오프 후 재시도하고, 상한 초과 시 CANCEL_FAILED로 이탈한다.
            log.warn("Failed to recover canceling payment {} (reservation {}).",
                    payment.getId(), payment.getReservationId(), exception);
            scheduleBackoff(payment, claim.token());
            return false;
        }
    }

    /**
     * 구버전의 분리된 상태 전이 사이에서 프로세스가 종료되어 FULFILLMENT_FAILED에 남은 결제를
     * 보상 취소 흐름으로 편입한다. 현재 신규 흐름은 실패 기록과 CANCELING 전이를 한 트랜잭션으로 묶는다.
     */
    public PaymentRecoveryResult recoverStuckFulfillmentFailures(Duration minAge) {
        return recoverCandidates(
                findRecoverable(PaymentStatus.FULFILLMENT_FAILED, minAge), PaymentStatus.FULFILLMENT_FAILED, minAge,
                this::recoverFulfillmentFailureClaim);
    }

    private boolean recoverFulfillmentFailureClaim(PaymentRecoveryClaim claim) {
        Payment payment = claim.payment();
        try {
            Payment cancelingPayment = paymentTransactionService.markCanceling(
                    payment.getId(), PaymentCancellationType.FULFILLMENT_COMPENSATION);
            recoverCancelation(cancelingPayment);
            markRecovered(cancelingPayment, claim.token());
            return true;
        } catch (PaymentRecoveryClaimLostException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            log.warn("Failed to recover fulfillment failed payment {} (reservation {}).",
                    payment.getId(), payment.getReservationId(), exception);
            scheduleBackoff(payment, claim.token());
            return false;
        }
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
        return recoverCandidates(
                findRecoverableApproved(minAge), PaymentStatus.APPROVED, minAge, this::recoverApprovalClaim);
    }

    private boolean recoverApprovalClaim(PaymentRecoveryClaim claim) {
        Payment payment = claim.payment();
        try {
            paymentReservationFinalizer.finalizeApprovedPayment(payment.getId());
            markRecovered(payment, claim.token());
            return true;
        } catch (PaymentRecoveryClaimLostException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            // 즉시 confirm 경로와 같은 분류기를 쓴다. 두 경로가 어긋나면 같은 예외를 한쪽은
            // 보상 취소로, 다른 쪽은 재시도로 처리하게 된다.
            if (PaymentFailureClassifier.isTransient(exception)) {
                log.warn("Transient failure while recovering approved payment {} (reservation {}).",
                        payment.getId(), payment.getReservationId(), exception);
                recordRecoveryFailure(payment, exception);
                scheduleBackoff(payment, claim.token());
                return false;
            }

            try {
                compensateApprovedPayment(payment, exception);
                markRecovered(payment, claim.token());
                return true;
            } catch (PaymentRecoveryClaimLostException lostException) {
                throw lostException;
            } catch (RuntimeException compensationException) {
                log.warn("Failed to recover approved payment {} (reservation {}).",
                        payment.getId(), payment.getReservationId(), compensationException);
                scheduleBackoff(payment, claim.token());
                return false;
            }
        }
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

    @FunctionalInterface
    private interface ClaimRecoverer {
        /** @return 성공 종결이면 true, 실패해 백오프를 예약했으면 false. claim 상실은 예외로 올린다. */
        boolean recover(PaymentRecoveryClaim claim);
    }

    /**
     * 후보를 순서대로 처리하되, 각 건은 처리 직전에 claim한다.
     *
     * <p>후보 전체를 먼저 claim하면 뒤쪽 건은 자기 차례가 오기 전에 lease(30초)가 만료될 수 있다.
     * PG 장애로 건당 수 초가 걸리는 상황이 정확히 복구가 필요한 상황이므로, lease가 감당할 시간을
     * 배치 전체가 아니라 한 건의 처리 시간으로 줄인다. claim에 실패한 후보(다른 작업자 소유, 백오프 중,
     * 상태 변경 등)는 세지 않고 건너뛴다. {@code scanned}는 claim에 성공해 처리를 시작한 건수다.
     *
     * <p>처리 중에도 lease가 만료되면 다른 작업자가 같은 결제를 claim할 수 있다. 그 뒤 이 작업자가 결과를
     * 기록하려 하면 token 검증이 {@link PaymentRecoveryClaimLostException}을 던진다. 이 건은 새 소유자가
     * 자기 결과를 기록하므로 실패로 세지 않고 건너뛴다. 예외를 밖으로 올리면 남은 배치와 이후 단계가
     * 함께 중단되므로 여기서 격리한다.
     */
    private PaymentRecoveryResult recoverCandidates(
            List<Payment> candidates,
            PaymentStatus expectedStatus,
            Duration minAge,
            ClaimRecoverer recoverer
    ) {
        int scanned = 0;
        int recovered = 0;
        int failed = 0;
        int claimLost = 0;
        for (Payment candidate : candidates) {
            PaymentRecoveryClaim claim = claim(candidate, expectedStatus, minAge);
            if (claim == null) {
                continue;
            }
            scanned++;
            try {
                if (recoverer.recover(claim)) {
                    recovered++;
                } else {
                    failed++;
                }
            } catch (PaymentRecoveryClaimLostException exception) {
                log.warn("Recovery claim on payment {} (reservation {}) was taken over by another worker "
                                + "before the result was written. Skipping without recording a failure.",
                        candidate.getId(), candidate.getReservationId(), exception);
                claimLost++;
            }
        }
        return new PaymentRecoveryResult(scanned, recovered, failed, claimLost);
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

    private PaymentRecoveryClaim claim(Payment payment, PaymentStatus expectedStatus, Duration minAge) {
        String token = UUID.randomUUID().toString();
        boolean claimed = paymentTransactionService.claimRecovery(
                payment.getId(), expectedStatus, token, RECOVERY_LEASE_DURATION, minAge);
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
            // 자동 처리에서 빠졌다. 로컬 대시보드에서 별도로 확인할 대상이다.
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
}
