package com.eventticketing.domain.payment;

import com.eventticketing.domain.payment.failure.PaymentFailure;
import com.eventticketing.domain.payment.failure.PaymentFailureRepository;
import com.eventticketing.domain.payment.failure.PaymentFailureType;
import com.eventticketing.domain.reservation.Reservation;
import com.eventticketing.domain.reservation.ReservationRepository;
import com.eventticketing.dto.payment.PaymentConfirmRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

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
        payment.confirming();

        Reservation reservation = reservationRepository.findByIdAndMemberIdForUpdate(payment.getReservationId(), memberId)
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));
        reservation.validatePayable();

        return new PaymentConfirmOperation(
                payment.getId(),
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
    public Payment markApproved(Long paymentId, String paymentKey) {
        Payment payment = findPaymentForUpdate(paymentId);
        payment.approve(paymentKey);
        return payment;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Payment markConfirmFailed(Long paymentId, String paymentKey) {
        Payment payment = findPaymentForUpdate(paymentId);
        payment.confirmFail(paymentKey);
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
    public Payment markCanceled(Long paymentId) {
        Payment payment = findPaymentForUpdate(paymentId);
        payment.cancel();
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

    private Payment findPaymentForUpdate(Long paymentId) {
        return paymentRepository.findById(paymentId)
                .orElseThrow(() -> new IllegalArgumentException("Payment not found."));
    }
}
