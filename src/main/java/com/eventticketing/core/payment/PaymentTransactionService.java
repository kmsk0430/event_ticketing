package com.eventticketing.core.payment;

import com.eventticketing.core.event.EventSchedule;
import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.core.payment.failure.PaymentFailure;
import com.eventticketing.core.payment.failure.PaymentFailureRepository;
import com.eventticketing.core.payment.failure.PaymentFailureType;
import com.eventticketing.core.payment.gateway.PaymentMethodDetails;
import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.core.reservation.ReservationRepository;
import com.eventticketing.core.reservation.ReservationStatus;
import com.eventticketing.core.payment.PaymentConfirmRequest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import com.eventticketing.core.payment.ledger.PaymentLedgerRecorder;

@Service
@RequiredArgsConstructor
public class PaymentTransactionService {

    private final PaymentRepository paymentRepository;
    private final ReservationRepository reservationRepository;
    private final EventScheduleRepository eventScheduleRepository;
    private final PaymentFailureRepository paymentFailureRepository;
    private final PaymentLedgerRecorder paymentLedgerRecorder;
    private final EntityManager entityManager;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PaymentConfirmOperation startConfirm(Long memberId, PaymentConfirmRequest request) {
        Payment payment = paymentRepository.findByOrderIdAndMemberId(request.orderId(), memberId)
                .orElseThrow(() -> new IllegalArgumentException("Payment not found."));

        if (!payment.getAmount().equals(request.amount())) {
            throw new IllegalArgumentException("Payment amount does not match.");
        }
        Reservation reservation = reservationRepository.findByIdAndMemberIdForUpdate(payment.getReservationId(), memberId)
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));

        boolean gatewayConfirmRequired;
        if (payment.getStatus() == PaymentStatus.READY) {
            payment.confirming(request.paymentKey());
            reservation.paymentPending();
            gatewayConfirmRequired = true;
        } else if (payment.getStatus() == PaymentStatus.CONFIRMING) {
            validateSamePaymentKey(payment, request.paymentKey());
            if (reservation.getStatus() != ReservationStatus.PAYMENT_PENDING) {
                throw new IllegalStateException("Confirming payment reservation is not payment pending.");
            }
            gatewayConfirmRequired = false;
        } else if (payment.getStatus() == PaymentStatus.APPROVED) {
            validateSamePaymentKey(payment, request.paymentKey());
            if (reservation.getStatus() != ReservationStatus.PAYMENT_PENDING
                    && reservation.getStatus() != ReservationStatus.RESERVED) {
                throw new IllegalStateException("Approved payment reservation cannot be finalized.");
            }
            gatewayConfirmRequired = false;
        } else {
            throw new IllegalStateException("Payment cannot be confirmed in the current status.");
        }

        return new PaymentConfirmOperation(
                payment.getId(),
                payment.getMemberId(),
                payment.getReservationId(),
                payment.getOrderId(),
                request.paymentKey(),
                payment.getAmount(),
                payment,
                gatewayConfirmRequired
        );
    }

    private void validateSamePaymentKey(Payment payment, String paymentKey) {
        if (!Objects.equals(payment.getPaymentKey(), paymentKey)) {
            throw new IllegalArgumentException("Payment key does not match.");
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PaymentRefundOperation startRefund(Long memberId, Long reservationId) {
        // 환불 마무리/복구와 같은 payment -> reservation 순서로 잠가 교차 요청의 데드락을 피한다.
        Payment payment = paymentRepository.findFirstByReservationIdAndMemberIdAndStatusInOrderByCreatedAtDesc(
                        reservationId,
                        memberId,
                        List.of(
                                PaymentStatus.APPROVED,
                                PaymentStatus.CANCELING,
                                PaymentStatus.CANCELED,
                                PaymentStatus.CANCEL_FAILED
                        )
                )
                .orElseThrow(() -> new IllegalStateException("Refundable payment not found."));
        Reservation reservation = reservationRepository.findByIdAndMemberIdForUpdate(reservationId, memberId)
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));

        boolean gatewayCancelRequired;
        if (payment.getStatus() == PaymentStatus.APPROVED) {
            reservation.validateRefundable();
            // 공연 시작 전에 시작된 환불의 재요청(CANCELING·CANCELED)은 시각과 무관하게 이어서 처리한다.
            validateBeforeShowtime(reservation);
            payment.canceling(PaymentCancellationType.USER_REFUND);
            gatewayCancelRequired = true;
        } else if (payment.getStatus() == PaymentStatus.CANCELING) {
            validateUserRefund(payment);
            if (reservation.getStatus() != ReservationStatus.RESERVED) {
                throw new IllegalStateException("Canceling payment reservation is not reserved.");
            }
            gatewayCancelRequired = false;
        } else if (payment.getStatus() == PaymentStatus.CANCELED) {
            validateUserRefund(payment);
            if (reservation.getStatus() != ReservationStatus.REFUNDED) {
                throw new IllegalStateException("Canceled payment reservation is not refunded.");
            }
            gatewayCancelRequired = false;
        } else {
            validateUserRefund(payment);
            throw new IllegalStateException("Payment refund requires manual review.");
        }

        return new PaymentRefundOperation(
                payment.getId(),
                payment.getPaymentKey(),
                payment,
                gatewayCancelRequired
        );
    }

    private void validateUserRefund(Payment payment) {
        if (payment.getCancellationType() != PaymentCancellationType.USER_REFUND) {
            throw new IllegalStateException("Payment is not a user refund.");
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Payment markApproved(Long paymentId, String paymentKey, PaymentMethodDetails methodDetails) {
        Payment payment = findPaymentForUpdate(paymentId);
        payment.approve(paymentKey, methodDetails);
        paymentLedgerRecorder.recordApproval(payment);
        return payment;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Payment markCanceling(Long paymentId, PaymentCancellationType cancellationType) {
        Payment payment = findPaymentForUpdate(paymentId);
        payment.canceling(cancellationType);
        return payment;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Payment markCancelFailed(Long paymentId) {
        Payment payment = findPaymentForUpdate(paymentId);
        payment.cancelFail();
        return payment;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Payment resumeCancelFailed(Long paymentId) {
        Payment payment = findPaymentForUpdate(paymentId);
        if (payment.getStatus() != PaymentStatus.CANCEL_FAILED) {
            throw new IllegalStateException("Only cancel failed payment can resume cancellation.");
        }
        if (payment.getCancellationType() == null
                || payment.getCancellationIdempotencyKey() == null
                || payment.getCancellationIdempotencyKey().isBlank()) {
            throw new IllegalStateException("Cancellation operation identity is required for safe retry.");
        }
        PaymentCancellationType cancellationType = payment.getCancellationType();
        payment.resetRecovery();
        payment.canceling(cancellationType);
        return payment;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(Long paymentId, PaymentFailureType type, Throwable exception) {
        paymentFailureRepository.save(PaymentFailure.unresolved(paymentId, type, exception));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claimRecovery(
            Long paymentId,
            PaymentStatus expectedStatus,
            String token,
            Duration leaseDuration
    ) {
        return claimRecovery(paymentId, expectedStatus, token, leaseDuration, Duration.ZERO);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claimRecovery(Long paymentId, PaymentStatus expectedStatus, String token,
                                 Duration leaseDuration, Duration minAge) {
        Payment payment = findPaymentForUpdate(paymentId);
        if (payment.getStatus() != expectedStatus) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        if (payment.getNextRecoveryAt() == null && !payment.getUpdatedAt().isBefore(now.minus(minAge))) {
            return false;
        }
        if (expectedStatus == PaymentStatus.APPROVED) {
            Reservation reservation = reservationRepository.findByIdForUpdate(payment.getReservationId())
                    .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));
            entityManager.refresh(reservation, LockModeType.PESSIMISTIC_WRITE);
            if (reservation.getStatus() != ReservationStatus.PAYMENT_PENDING) {
                return false;
            }
        }
        return payment.claimRecovery(token, now.plus(leaseDuration), now);
    }

    /**
     * 복구 1회 실패에 대한 재시도 제어(카운트 증가 + 백오프 예약, 한도 초과 시 자동 대상 이탈)를
     * 결제 레코드에 반영한다. 감사 이력(PaymentFailure) 기록은 별도 {@link #recordFailure}가 담당한다.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    /**
     * @return 재시도 상한을 넘겨 자동 복구에서 이탈했으면 true
     */
    public boolean scheduleRecoveryBackoff(Long paymentId, int maxAttempts, Duration baseBackoff, Duration maxBackoff) {
        Payment payment = findPaymentForUpdate(paymentId);
        return payment.recordRecoveryFailure(maxAttempts, baseBackoff, maxBackoff, LocalDateTime.now());
    }


    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean scheduleRecoveryBackoff(
            Long paymentId,
            String recoveryToken,
            int maxAttempts,
            Duration baseBackoff,
            Duration maxBackoff
    ) {
        Payment payment = findPaymentForUpdate(paymentId);
        payment.validateRecoveryClaim(recoveryToken);
        boolean exited = payment.recordRecoveryFailure(
                maxAttempts, baseBackoff, maxBackoff, LocalDateTime.now());
        payment.releaseRecoveryClaim(recoveryToken);
        return exited;
    }

    /**
     * 복구가 성공적으로 마무리되면 재시도 제어 상태를 초기화하고, 해당 결제의 미해결 실패 이력을 종결 처리한다.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registerRecoverySuccess(Long paymentId) {
        Payment payment = findPaymentForUpdate(paymentId);
        payment.resetRecovery();
        paymentFailureRepository.markResolvedByPaymentId(paymentId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registerRecoverySuccess(Long paymentId, String recoveryToken) {
        Payment payment = findPaymentForUpdate(paymentId);
        payment.validateRecoveryClaim(recoveryToken);
        payment.resetRecovery();
        payment.releaseRecoveryClaim(recoveryToken);
        paymentFailureRepository.markResolvedByPaymentId(paymentId);
    }

    private void validateBeforeShowtime(Reservation reservation) {
        EventSchedule schedule = eventScheduleRepository.findById(reservation.getScheduleId())
                .orElseThrow(() -> new IllegalArgumentException("Event schedule not found."));
        schedule.validateUserRefundable(LocalDateTime.now());
    }

    private Payment findPaymentForUpdate(Long paymentId) {
        Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new IllegalArgumentException("Payment not found."));
        // OSIV에서 후보 조회가 캐시한 엔티티는 락 획득만으로 최신 값이 되지 않는다.
        // 잠금을 유지한 채 DB 값을 다시 읽어 token과 retry count의 덮어쓰기를 막는다.
        entityManager.refresh(payment, LockModeType.PESSIMISTIC_WRITE);
        return payment;
    }
}
