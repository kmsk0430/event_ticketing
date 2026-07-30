package com.eventticketing.domain.payment;

import com.eventticketing.domain.payment.failure.PaymentFailure;
import com.eventticketing.domain.payment.failure.PaymentFailureRepository;
import com.eventticketing.domain.payment.failure.PaymentFailureType;
import com.eventticketing.domain.payment.gateway.PaymentMethodDetails;
import com.eventticketing.domain.reservation.Reservation;
import com.eventticketing.domain.reservation.ReservationRepository;
import com.eventticketing.dto.payment.PaymentConfirmRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class PaymentTransactionService {

    private final PaymentRepository paymentRepository;
    private final ReservationRepository reservationRepository;
    private final PaymentFailureRepository paymentFailureRepository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PaymentConfirmOperation startConfirm(Long memberId, PaymentConfirmRequest request) {
        Payment payment = paymentRepository.findByOrderIdAndMemberId(request.orderId(), memberId)
                .orElseThrow(() -> new IllegalArgumentException("Payment not found."));

        if (!payment.getAmount().equals(request.amount())) {
            throw new IllegalArgumentException("Payment amount does not match.");
        }
        payment.confirming(request.paymentKey());

        Reservation reservation = reservationRepository.findByIdAndMemberIdForUpdate(payment.getReservationId(), memberId)
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));
        reservation.paymentPending();

        return new PaymentConfirmOperation(
                payment.getId(),
                payment.getMemberId(),
                payment.getReservationId(),
                payment.getOrderId(),
                request.paymentKey(),
                payment.getAmount()
        );
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PaymentRefundOperation startRefund(Long memberId, Long reservationId) {
        Reservation reservation = reservationRepository.findByIdAndMemberIdForUpdate(reservationId, memberId)
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));
        reservation.validateRefundable();

        Payment payment = paymentRepository.findByReservationIdAndStatus(reservationId, PaymentStatus.APPROVED)
                .orElseThrow(() -> new IllegalStateException("Approved payment not found."));
        payment.canceling(PaymentCancellationType.USER_REFUND);

        return new PaymentRefundOperation(
                payment.getId(),
                payment.getPaymentKey()
        );
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Payment markApproved(Long paymentId, String paymentKey, PaymentMethodDetails methodDetails) {
        Payment payment = findPaymentForUpdate(paymentId);
        payment.approve(paymentKey, methodDetails);
        return payment;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Payment markFulfillmentFailed(Long paymentId) {
        Payment payment = findPaymentForUpdate(paymentId);
        payment.fulfillmentFail();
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
    public void recordFailure(Long paymentId, PaymentFailureType type, Throwable exception) {
        paymentFailureRepository.save(PaymentFailure.unresolved(paymentId, type, exception));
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

    /**
     * 복구가 성공적으로 마무리되면 재시도 제어 상태를 초기화하고, 해당 결제의 미해결 실패 이력을 종결 처리한다.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void registerRecoverySuccess(Long paymentId) {
        Payment payment = findPaymentForUpdate(paymentId);
        payment.resetRecovery();
        paymentFailureRepository.markResolvedByPaymentId(paymentId);
    }

    private Payment findPaymentForUpdate(Long paymentId) {
        return paymentRepository.findById(paymentId)
                .orElseThrow(() -> new IllegalArgumentException("Payment not found."));
    }
}
