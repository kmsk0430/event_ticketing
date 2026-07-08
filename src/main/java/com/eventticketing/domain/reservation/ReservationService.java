package com.eventticketing.domain.reservation;

import com.eventticketing.domain.event.EventScheduleRepository;
import com.eventticketing.domain.member.MemberRepository;
import com.eventticketing.domain.payment.Payment;
import com.eventticketing.domain.payment.PaymentRepository;
import com.eventticketing.domain.payment.PaymentStatus;
import com.eventticketing.domain.scheduleseat.ScheduleSeat;
import com.eventticketing.domain.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.domain.scheduleseat.ScheduleSeatStatus;
import com.eventticketing.dto.reservation.ReservationDisplay;
import com.eventticketing.dto.reservation.ReservationHoldRequest;
import com.eventticketing.dto.reservation.ReservationResponse;
import com.eventticketing.dto.reservation.ReservationSummaryResponse;
import com.eventticketing.global.response.PageResponse;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Transactional
public class ReservationService {

    private static final Duration HOLD_TTL = Duration.ofMinutes(5);

    private final ReservationRepository reservationRepository;
    private final MemberRepository memberRepository;
    private final EventScheduleRepository eventScheduleRepository;
    private final ScheduleSeatRepository scheduleSeatRepository;
    private final StringRedisTemplate redisTemplate;
    private final PaymentRepository paymentRepository;
    private final ReservationDisplayResolver reservationDisplayResolver;

    public ReservationResponse holdWithRedis(Long memberId, ReservationHoldRequest request) {
        String holdKey = holdKey(request.scheduleId(), request.scheduleSeatId());
        Boolean acquired = redisTemplate.opsForValue()
                .setIfAbsent(holdKey, String.valueOf(memberId), HOLD_TTL);

        if (!Boolean.TRUE.equals(acquired)) {
            throw new IllegalStateException("Schedule seat is not available.");
        }

        try {
            int updated = scheduleSeatRepository.holdIfAvailable(
                    request.scheduleSeatId(),
                    request.scheduleId(),
                    ScheduleSeatStatus.AVAILABLE,
                    ScheduleSeatStatus.HOLD
            );
            if (updated == 0) {
                throw new IllegalStateException("Schedule seat is not available.");
            }

            Reservation reservation = Reservation.hold(memberId, request.scheduleId(), request.scheduleSeatId());
            Reservation savedReservation = reservationRepository.save(reservation);

            return ReservationResponse.from(savedReservation);
        } catch (RuntimeException exception) {
            redisTemplate.delete(holdKey);
            throw exception;
        }
    }

    public ReservationResponse confirmPaid(Long memberId, Long reservationId) {
        Reservation reservation = reservationRepository.findByIdAndMemberIdForUpdate(reservationId, memberId)
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));

        completePaidReservation(reservation);

        return ReservationResponse.from(reservation);
    }

    public Payment finalizeApprovedPayment(Long paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new IllegalArgumentException("Payment not found."));
        if (payment.getStatus() != PaymentStatus.APPROVED) {
            throw new IllegalStateException("Only approved payment can finalize reservation.");
        }
        Reservation reservation = reservationRepository.findByIdForUpdate(payment.getReservationId())
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));
        if (reservation.getStatus() == ReservationStatus.RESERVED) {
            return payment;
        }

        completePaidReservation(reservation);
        return payment;
    }

    /**
     * confirm 실패를 마무리한다. 결제 CONFIRM_FAILED + 예약 PAYMENT_PENDING→HOLD 복원을 한 트랜잭션으로
     * 함께 반영하므로, 도중에 실패하면 모두 롤백되어 결제는 CONFIRMING으로 남는다. 그 상태는 복구 잡
     * (recoverStuckConfirmings)이 다시 마무리하므로 "결제는 실패인데 예약만 PAYMENT_PENDING"인 고아가 안 생긴다.
     *
     * <p>대상 예약은 결제에서 파생하고 paymentId 하나만 받으므로 불일치 조합이 표현될 수 없다. 결제 전이는
     * {@code confirmFail}이 CONFIRMING만 허용(이미 CONFIRM_FAILED면 멱등)하므로, 동시에 승인된(APPROVED)
     * 결제를 잘못 실패 처리하지 않는다.
     */
    public Payment releaseConfirmFailed(Long paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new IllegalArgumentException("Payment not found."));
        payment.confirmFail(payment.getPaymentKey());

        Reservation reservation = reservationRepository.findByIdForUpdate(payment.getReservationId())
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));
        if (reservation.getStatus() == ReservationStatus.PAYMENT_PENDING) {
            reservation.paymentFail();
        }

        return payment;
    }

    /**
     * 결제 취소(PG 호출) 후 로컬 정합성을 한 트랜잭션으로 마무리한다.
     * 결제 CANCELED + 예약 REFUNDED + 좌석 AVAILABLE가 원자적으로 함께 반영되므로,
     * 도중에 실패/프로세스 종료가 나면 모두 롤백되어 결제는 CANCELING으로 남는다.
     * 그 상태는 복구 스케줄러가 멱등 재취소로 다시 마무리한다. 각 전이는 멱등하므로 재실행해도 안전하다.
     *
     * <p>인가는 호출 전 {@code startRefund}에서 끝나므로 여기서는 회원 검증을 하지 않는다
     * (복구 스케줄러는 회원 컨텍스트가 없다).
     *
     * <p>대상 예약은 호출자가 따로 넘기지 않고 결제에서 파생한다. paymentId 하나만 받으므로
     * "A 결제를 취소하면서 B 예약을 환불"하는 불일치 조합 자체가 표현될 수 없다.
     */
    public Payment finalizeRefund(Long paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new IllegalArgumentException("Payment not found."));
        if (payment.getStatus() != PaymentStatus.CANCELED) {
            payment.cancel();
        }

        Reservation reservation = reservationRepository.findByIdForUpdate(payment.getReservationId())
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));
        if (reservation.getStatus() != ReservationStatus.REFUNDED) {
            reservation.refund();
            ScheduleSeat scheduleSeat = scheduleSeatRepository.findByIdForUpdate(reservation.getScheduleSeatId())
                    .orElseThrow(() -> new IllegalArgumentException("Schedule seat not found."));
            scheduleSeat.available();
            redisTemplate.delete(holdKey(reservation.getScheduleId(), reservation.getScheduleSeatId()));
        }

        return payment;
    }

    /**
     * PG 승인 후 예약 확정 실패로 발생한 보상 취소를 마무리한다.
     * 사용자 환불과 달리 예약은 RESERVED가 아니므로 REFUNDED로 만들지 않는다.
     */
    public Payment finalizeFulfillmentCompensation(Long paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new IllegalArgumentException("Payment not found."));
        if (payment.getStatus() != PaymentStatus.CANCELED) {
            payment.cancel();
        }

        Reservation reservation = reservationRepository.findByIdForUpdate(payment.getReservationId())
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));
        if (reservation.getStatus() == ReservationStatus.HOLD
                || reservation.getStatus() == ReservationStatus.PAYMENT_PENDING) {
            reservation.cancel();
            releaseSeatAndHoldKey(reservation);
            return payment;
        }
        if (reservation.getStatus() == ReservationStatus.EXPIRED
                || reservation.getStatus() == ReservationStatus.CANCELED) {
            return payment;
        }

        throw new IllegalStateException("Fulfillment compensation reservation is already finalized.");
    }

    public PageResponse<ReservationSummaryResponse> getMyReservations(Long memberId, Pageable pageable) {
        Page<Reservation> reservations = reservationRepository.findAllByMemberId(memberId, pageable);
        Map<Long, ReservationDisplay> displays = reservationDisplayResolver.resolve(reservations.getContent());

        return PageResponse.from(
                reservations.map(reservation ->
                        ReservationSummaryResponse.of(reservation, displays.get(reservation.getId())))
        );
    }

    public ReservationResponse getReservation(Long memberId, Long reservationId) {
        Reservation reservation = reservationRepository.findByIdAndMemberId(reservationId, memberId)
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));

        return ReservationResponse.from(reservation);
    }

    public ReservationResponse cancel(Long memberId, Long reservationId) {
        Reservation reservation = reservationRepository.findByIdAndMemberIdForUpdate(reservationId, memberId)
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));

        reservation.cancel();
        ScheduleSeat scheduleSeat = scheduleSeatRepository.findByIdForUpdate(reservation.getScheduleSeatId())
                .orElseThrow(() -> new IllegalArgumentException("Schedule seat not found."));
        scheduleSeat.available();
        cancelReadyPayments(reservation.getId());
        redisTemplate.delete(holdKey(reservation.getScheduleId(), reservation.getScheduleSeatId()));

        return ReservationResponse.from(reservation);
    }

    private void cancelReadyPayments(Long reservationId) {
        paymentRepository.findAllByReservationIdAndStatusIn(
                reservationId,
                List.of(PaymentStatus.READY)
        ).forEach(payment -> {
            if (payment.getStatus() == PaymentStatus.READY) {
                payment.cancel();
            }
        });
    }

    private void releaseSeatAndHoldKey(Reservation reservation) {
        ScheduleSeat scheduleSeat = scheduleSeatRepository.findByIdForUpdate(reservation.getScheduleSeatId())
                .orElseThrow(() -> new IllegalArgumentException("Schedule seat not found."));
        scheduleSeat.available();
        redisTemplate.delete(holdKey(reservation.getScheduleId(), reservation.getScheduleSeatId()));
    }

    private void completePaidReservation(Reservation reservation) {
        reservation.confirmPaid();
        ScheduleSeat scheduleSeat = scheduleSeatRepository.findByIdForUpdate(reservation.getScheduleSeatId())
                .orElseThrow(() -> new IllegalArgumentException("Schedule seat not found."));
        scheduleSeat.reserve();
        redisTemplate.delete(holdKey(reservation.getScheduleId(), reservation.getScheduleSeatId()));
    }

    private String holdKey(Long scheduleId, Long scheduleSeatId) {
        return "event-ticketing:schedule:%d:schedule-seat:%d:hold".formatted(scheduleId, scheduleSeatId);
    }

    private void validateScheduleSeat(Long scheduleId, ScheduleSeat scheduleSeat) {
        if (!scheduleSeat.getScheduleId().equals(scheduleId)) {
            throw new IllegalArgumentException("Schedule seat does not belong to event schedule.");
        }
    }

    //test
    public ReservationResponse holdWithConditionalUpdate(Long memberId, ReservationHoldRequest request) {
        if (!memberRepository.existsById(memberId)) {
            throw new IllegalArgumentException("Member not found.");
        }
        if (!eventScheduleRepository.existsById(request.scheduleId())) {
            throw new IllegalArgumentException("Event schedule not found.");
        }

        int updated = scheduleSeatRepository.holdIfAvailable(
                request.scheduleSeatId(),
                request.scheduleId(),
                ScheduleSeatStatus.AVAILABLE,
                ScheduleSeatStatus.HOLD
        );
        if (updated == 0) {
            if (!scheduleSeatRepository.existsById(request.scheduleSeatId())) {
                throw new IllegalArgumentException("Schedule seat not found.");
            }
            if (!scheduleSeatRepository.existsByIdAndScheduleId(request.scheduleSeatId(), request.scheduleId())) {
                throw new IllegalArgumentException("Schedule seat does not belong to event schedule.");
            }
            throw new IllegalStateException("Schedule seat is not available.");
        }

        if (reservationRepository.existsByScheduleIdAndScheduleSeatIdAndStatusIn(
                request.scheduleId(),
                request.scheduleSeatId(),
                List.of(ReservationStatus.HOLD, ReservationStatus.RESERVED)
        )) {
            throw new IllegalStateException("Schedule seat is not available.");
        }

        Reservation reservation = Reservation.hold(memberId, request.scheduleId(), request.scheduleSeatId());
        Reservation savedReservation = reservationRepository.save(reservation);

        return ReservationResponse.from(savedReservation);
    }

    //test
    public ReservationResponse holdWithPessimisticLock(Long memberId, ReservationHoldRequest request) {
        if (!memberRepository.existsById(memberId)) {
            throw new IllegalArgumentException("Member not found.");
        }
        if (!eventScheduleRepository.existsById(request.scheduleId())) {
            throw new IllegalArgumentException("Event schedule not found.");
        }

        ScheduleSeat scheduleSeat = scheduleSeatRepository.findByIdForUpdate(request.scheduleSeatId())
                .orElseThrow(() -> new IllegalArgumentException("Schedule seat not found."));
        validateScheduleSeat(request.scheduleId(), scheduleSeat);
        if (scheduleSeat.getStatus() != ScheduleSeatStatus.AVAILABLE) {
            throw new IllegalStateException("Schedule seat is not available.");
        }

        if (reservationRepository.existsByScheduleIdAndScheduleSeatIdAndStatusIn(
                request.scheduleId(),
                request.scheduleSeatId(),
                List.of(ReservationStatus.HOLD, ReservationStatus.RESERVED)
        )) {
            throw new IllegalStateException("Schedule seat is not available.");
        }

        scheduleSeat.hold();

        Reservation reservation = Reservation.hold(memberId, request.scheduleId(), request.scheduleSeatId());
        Reservation savedReservation = reservationRepository.save(reservation);

        return ReservationResponse.from(savedReservation);
    }
}
