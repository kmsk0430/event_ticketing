package com.eventticketing.core.payment;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.core.reservation.ReservationRepository;
import com.eventticketing.core.reservation.ReservationHoldKeyManager;
import com.eventticketing.core.reservation.ReservationStatus;
import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import com.eventticketing.core.payment.ledger.PaymentLedgerRecorder;

@Service
@RequiredArgsConstructor
@Transactional
public class PaymentReservationFinalizer {

    private final PaymentRepository paymentRepository;
    private final ReservationRepository reservationRepository;
    private final ScheduleSeatRepository scheduleSeatRepository;
    private final ReservationHoldKeyManager reservationHoldKeyManager;
    private final PaymentLedgerRecorder paymentLedgerRecorder;

    public Payment finalizeApprovedPayment(Long paymentId) {
        Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_NOT_FOUND));
        if (payment.getStatus() != PaymentStatus.APPROVED) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_INVALID, "Only approved payment can finalize reservation.");
        }
        Reservation reservation = reservationRepository.findByIdForUpdate(payment.getReservationId())
                .orElseThrow(() -> new BusinessException(ErrorCode.RESERVATION_NOT_FOUND));
        if (reservation.getStatus() == ReservationStatus.RESERVED) {
            return payment;
        }

        completePaidReservation(reservation);
        return payment;
    }

    public Payment releaseConfirmFailed(Long paymentId) {
        Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_NOT_FOUND));
        payment.confirmFail(payment.getPaymentKey());

        Reservation reservation = reservationRepository.findByIdForUpdate(payment.getReservationId())
                .orElseThrow(() -> new BusinessException(ErrorCode.RESERVATION_NOT_FOUND));
        if (reservation.getStatus() == ReservationStatus.PAYMENT_PENDING) {
            reservation.paymentFail();
        }

        return payment;
    }

    public Payment finalizeRefund(Long paymentId) {
        Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_NOT_FOUND));
        if (payment.getStatus() != PaymentStatus.CANCELED) {
            payment.cancel();
        }

        Reservation reservation = reservationRepository.findByIdForUpdate(payment.getReservationId())
                .orElseThrow(() -> new BusinessException(ErrorCode.RESERVATION_NOT_FOUND));
        if (reservation.getStatus() != ReservationStatus.REFUNDED) {
            reservation.refund();
            for (Long seatId : reservation.getScheduleSeatIds()) {
                ScheduleSeat scheduleSeat = scheduleSeatRepository.findByIdForUpdate(seatId)
                        .orElseThrow(() -> new BusinessException(ErrorCode.SCHEDULE_SEAT_NOT_FOUND));
                scheduleSeat.available();
                reservationHoldKeyManager.deleteAfterCommit(
                        reservation.getScheduleId(),
                        seatId,
                        reservation.getHoldToken()
                );
            }
        }

        paymentLedgerRecorder.recordRefund(payment);

        return payment;
    }

    public Payment finalizeFulfillmentCompensation(Long paymentId) {
        Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_NOT_FOUND));
        if (payment.getStatus() != PaymentStatus.CANCELED) {
            payment.cancel();
        }

        Reservation reservation = reservationRepository.findByIdForUpdate(payment.getReservationId())
                .orElseThrow(() -> new BusinessException(ErrorCode.RESERVATION_NOT_FOUND));
        if (reservation.getStatus() == ReservationStatus.HOLD
                || reservation.getStatus() == ReservationStatus.PAYMENT_PENDING) {
            reservation.cancelAfterPaymentFailure();
            releaseSeatAndHoldKey(reservation);
            paymentLedgerRecorder.recordRefund(payment);
            return payment;
        }
        if (reservation.getStatus() == ReservationStatus.EXPIRED
                || reservation.getStatus() == ReservationStatus.CANCELED) {
            paymentLedgerRecorder.recordRefund(payment);
            return payment;
        }

        throw new BusinessException(ErrorCode.RESERVATION_STATE_INVALID, "Fulfillment compensation reservation is already finalized.");
    }

    private void releaseSeatAndHoldKey(Reservation reservation) {
        for (Long seatId : reservation.getScheduleSeatIds()) {
            ScheduleSeat scheduleSeat = scheduleSeatRepository.findByIdForUpdate(seatId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.SCHEDULE_SEAT_NOT_FOUND));
            scheduleSeat.available();
            reservationHoldKeyManager.deleteAfterCommit(
                    reservation.getScheduleId(),
                    seatId,
                    reservation.getHoldToken()
            );
        }
    }

    private void completePaidReservation(Reservation reservation) {
        reservation.confirmPaid();
        for (Long seatId : reservation.getScheduleSeatIds()) {
            ScheduleSeat scheduleSeat = scheduleSeatRepository.findByIdForUpdate(seatId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.SCHEDULE_SEAT_NOT_FOUND));
            scheduleSeat.reserve();
            reservationHoldKeyManager.deleteAfterCommit(
                    reservation.getScheduleId(),
                    seatId,
                    reservation.getHoldToken()
            );
        }
    }
}
