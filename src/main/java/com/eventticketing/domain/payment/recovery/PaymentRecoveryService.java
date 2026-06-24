package com.eventticketing.domain.payment.recovery;

import com.eventticketing.domain.payment.Payment;
import com.eventticketing.domain.payment.PaymentCancellationType;
import com.eventticketing.domain.payment.PaymentRepository;
import com.eventticketing.domain.payment.PaymentTransactionService;
import com.eventticketing.domain.payment.PaymentStatus;
import com.eventticketing.domain.payment.failure.PaymentFailureType;
import com.eventticketing.domain.payment.gateway.PaymentGateway;
import com.eventticketing.domain.payment.gateway.PaymentLookupResult;
import com.eventticketing.domain.reservation.ReservationService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * CANCELING에 멈춘 결제를 마무리하는 복구 로직. 스케줄러(자동)와 운영 API(수동) 양쪽에서 호출한다.
 *
 * <p>CANCELING은 PG 취소 진행 상태일 뿐 취소 목적을 설명하지 못한다. 사용자 환불과 예약 확정 실패
 * 보상 취소는 PG 취소는 같지만 로컬 예약/좌석 후처리가 다르므로, {@code cancellationType}을 기준으로
 * 목적별 마무리 로직을 분기한다.
 *
 * <p>반대로 PG 취소 호출 "자체"가 실패한 건은 CANCEL_FAILED로 남는데, 이는 반복적인 PG 실패를
 * 의미하므로 자동 재시도 대상에서 의도적으로 제외한다(수동 운영 처리 영역). 자세한 보류 사유와 재검토
 * 시점은 AGENTS.md "보류된 결정"과 docs/todo.md 후속 과제를 참조한다.
 *
 * <p>주의: CANCELING은 gateway.cancel "이전"에 찍히므로 PG 취소가 실제로 됐는지 알 수 없다.
 * 그래서 gateway.cancel을 멱등으로 재호출한 뒤 마무리한다. 이미 취소된 건을 게이트웨이가 멱등하게
 * 처리한다고 가정하므로, 실 Toss 연동 시에는 Idempotency-Key와 "이미 취소됨" 응답 처리가 추가로 필요하다.
 */
@Service
@RequiredArgsConstructor
public class PaymentRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(PaymentRecoveryService.class);

    private static final int RECOVERY_BATCH_SIZE = 100;
    private static final String RECOVERY_CANCEL_REASON = "Payment cancellation recovery.";
    private static final String APPROVED_COMPENSATION_CANCEL_REASON = "Approved payment recovery compensation.";

    private final PaymentRepository paymentRepository;
    private final PaymentGateway paymentGateway;
    private final ReservationService reservationService;
    private final PaymentTransactionService paymentTransactionService;

    /**
     * PG 승인 결과가 불명확한 채 CONFIRMING에 멈춘 결제를 PG 조회로 복구한다.
     */
    public PaymentRecoveryResult recoverStuckConfirmings(Duration minAge) {
        LocalDateTime cutoff = LocalDateTime.now().minus(minAge);
        List<Payment> stuck = paymentRepository.findByStatusAndUpdatedAtBeforeOrderByUpdatedAtAsc(
                PaymentStatus.CONFIRMING,
                cutoff,
                PageRequest.of(0, RECOVERY_BATCH_SIZE)
        );

        int recovered = 0;
        int failed = 0;
        for (Payment payment : stuck) {
            try {
                if (payment.getPaymentKey() == null || payment.getPaymentKey().isBlank()) {
                    throw new IllegalStateException("Confirming payment key is required.");
                }

                PaymentLookupResult lookupResult = paymentGateway.getPayment(payment.getPaymentKey());
                if (lookupResult.isApproved()) {
                    recoverApprovedConfirming(payment, lookupResult);
                    recovered++;
                    continue;
                }

                if (lookupResult.isFailedOrNotFound()) {
                    failConfirming(payment);
                    recovered++;
                    continue;
                }

                failed++;
            } catch (RuntimeException exception) {
                log.warn("Failed to recover confirming payment {} (reservation {}).",
                        payment.getId(), payment.getReservationId(), exception);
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
        LocalDateTime cutoff = LocalDateTime.now().minus(minAge);
        List<Payment> stuck = paymentRepository.findByStatusAndUpdatedAtBeforeOrderByUpdatedAtAsc(
                PaymentStatus.CANCELING,
                cutoff,
                PageRequest.of(0, RECOVERY_BATCH_SIZE)
        );

        int recovered = 0;
        int failed = 0;
        for (Payment payment : stuck) {
            try {
                paymentGateway.cancel(payment.getPaymentKey(), RECOVERY_CANCEL_REASON);
                finalizeByCancellationType(payment);
                recovered++;
            } catch (RuntimeException exception) {
                // 한 건 실패가 배치 전체를 막지 않도록 격리한다. 상태는 CANCELING으로 남아 다음 실행에서 다시 시도된다.
                log.warn("Failed to recover canceling payment {} (reservation {}).",
                        payment.getId(), payment.getReservationId(), exception);
                failed++;
            }
        }

        return new PaymentRecoveryResult(stuck.size(), recovered, failed);
    }

    /**
     * PG 승인은 완료됐지만 예약 확정 트랜잭션 전후로 프로세스가 종료된 APPROVED 결제를 복구한다.
     */
    public PaymentRecoveryResult recoverStuckApprovals(Duration minAge) {
        LocalDateTime cutoff = LocalDateTime.now().minus(minAge);
        List<Payment> stuck = paymentRepository.findByStatusAndUpdatedAtBeforeOrderByUpdatedAtAsc(
                PaymentStatus.APPROVED,
                cutoff,
                PageRequest.of(0, RECOVERY_BATCH_SIZE)
        );

        int recovered = 0;
        int failed = 0;
        for (Payment payment : stuck) {
            try {
                reservationService.finalizeApprovedPayment(payment.getId());
                recovered++;
            } catch (TransientDataAccessException exception) {
                log.warn("Transient failure while recovering approved payment {} (reservation {}).",
                        payment.getId(), payment.getReservationId(), exception);
                failed++;
            } catch (RuntimeException exception) {
                try {
                    compensateApprovedPayment(payment, exception);
                    recovered++;
                } catch (RuntimeException compensationException) {
                    log.warn("Failed to recover approved payment {} (reservation {}).",
                            payment.getId(), payment.getReservationId(), compensationException);
                    failed++;
                }
            }
        }

        return new PaymentRecoveryResult(stuck.size(), recovered, failed);
    }

    private void finalizeByCancellationType(Payment payment) {
        if (payment.getCancellationType() == PaymentCancellationType.USER_REFUND) {
            reservationService.finalizeRefund(payment.getId());
            return;
        }
        if (payment.getCancellationType() == PaymentCancellationType.FULFILLMENT_COMPENSATION) {
            reservationService.finalizeFulfillmentCompensation(payment.getId());
            return;
        }
        throw new IllegalStateException("Payment cancellation type is required.");
    }

    private void recoverApprovedConfirming(Payment payment, PaymentLookupResult lookupResult) {
        validateLookupResult(payment, lookupResult);
        paymentTransactionService.markApproved(payment.getId(), lookupResult.paymentKey());
        try {
            reservationService.finalizeApprovedPayment(payment.getId());
        } catch (TransientDataAccessException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            compensateApprovedPayment(payment, exception);
        }
    }

    private void failConfirming(Payment payment) {
        RuntimeException cause = new IllegalStateException("Confirming payment was not approved by gateway.");
        // 결제 CONFIRM_FAILED + 예약 HOLD 복원을 한 트랜잭션으로 묶는다. recordFailure는 전이 뒤에 두어
        // (전이가 커밋되면 더는 CONFIRMING이 아니라 재선택되지 않으므로) 재시도 시 이력 중복을 피한다.
        reservationService.releaseConfirmFailed(payment.getId());
        paymentTransactionService.recordFailure(payment.getId(), PaymentFailureType.CONFIRM_FAILED, cause);
    }

    private void compensateApprovedPayment(Payment payment, RuntimeException cause) {
        paymentTransactionService.markFulfillmentFailed(payment.getId());
        paymentTransactionService.recordFailure(payment.getId(), PaymentFailureType.FULFILLMENT_FAILED, cause);
        paymentTransactionService.markCanceling(
                payment.getId(),
                PaymentCancellationType.FULFILLMENT_COMPENSATION
        );
        try {
            paymentGateway.cancel(payment.getPaymentKey(), APPROVED_COMPENSATION_CANCEL_REASON);
        } catch (RuntimeException exception) {
            recordCancelFailure(payment, exception);
            throw exception;
        }
        reservationService.finalizeFulfillmentCompensation(payment.getId());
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
}
