package com.eventticketing.domain.reservation;

import com.eventticketing.domain.event.EventScheduleRepository;
import com.eventticketing.domain.member.MemberRepository;
import com.eventticketing.domain.payment.PaymentRepository;
import com.eventticketing.domain.payment.PaymentStatus;
import com.eventticketing.domain.scheduleseat.ScheduleSeat;
import com.eventticketing.domain.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.domain.scheduleseat.ScheduleSeatStatus;
import com.eventticketing.dto.reservation.ReservationHoldRequest;
import com.eventticketing.dto.reservation.ReservationResponse;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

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

        reservation.confirmPaid();
        ScheduleSeat scheduleSeat = scheduleSeatRepository.findByIdForUpdate(reservation.getScheduleSeatId())
                .orElseThrow(() -> new IllegalArgumentException("Schedule seat not found."));
        scheduleSeat.reserve();
        redisTemplate.delete(holdKey(reservation.getScheduleId(), reservation.getScheduleSeatId()));

        return ReservationResponse.from(reservation);
    }

    public ReservationResponse markRefunded(Long memberId, Long reservationId) {
        Reservation reservation = reservationRepository.findByIdAndMemberIdForUpdate(reservationId, memberId)
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));

        reservation.refund();
        ScheduleSeat scheduleSeat = scheduleSeatRepository.findByIdForUpdate(reservation.getScheduleSeatId())
                .orElseThrow(() -> new IllegalArgumentException("Schedule seat not found."));
        scheduleSeat.available();
        redisTemplate.delete(holdKey(reservation.getScheduleId(), reservation.getScheduleSeatId()));

        return ReservationResponse.from(reservation);
    }

    public List<ReservationResponse> getMyReservations(Long memberId) {
        return reservationRepository.findAllByMemberIdOrderByCreatedAtDesc(memberId).stream()
                .map(ReservationResponse::from)
                .toList();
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
