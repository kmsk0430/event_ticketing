package com.eventticketing.domain.reservation;

import com.eventticketing.domain.event.EventScheduleRepository;
import com.eventticketing.domain.member.MemberRepository;
import com.eventticketing.domain.seat.SeatRepository;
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
    private final SeatRepository seatRepository;
    private final StringRedisTemplate redisTemplate;

    public ReservationResponse holdWithRedis(Long memberId, ReservationHoldRequest request) {
        String holdKey = holdKey(request.scheduleId(), request.seatId());
        Boolean acquired = redisTemplate.opsForValue()
                .setIfAbsent(holdKey, String.valueOf(memberId), HOLD_TTL);

        if (!Boolean.TRUE.equals(acquired)) {
            throw new IllegalStateException("Seat is not available.");
        }

        try {
            if (!memberRepository.existsById(memberId)) {
                throw new IllegalArgumentException("Member not found.");
            }

            if (!eventScheduleRepository.existsById(request.scheduleId())) {
                throw new IllegalArgumentException("Event schedule not found.");
            }
            if (!seatRepository.existsById(request.seatId())) {
                throw new IllegalArgumentException("Seat not found.");
            }
            if (reservationRepository.existsByScheduleIdAndSeatIdAndStatusIn(
                    request.scheduleId(),
                    request.seatId(),
                    List.of(ReservationStatus.HOLD, ReservationStatus.RESERVED)
            )) {
                throw new IllegalStateException("Seat is not available.");
            }

            Reservation reservation = Reservation.hold(memberId, request.scheduleId(), request.seatId());
            Reservation savedReservation = reservationRepository.save(reservation);

            return ReservationResponse.from(savedReservation);
        } catch (RuntimeException exception) {
            redisTemplate.delete(holdKey);
            throw exception;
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
        if (!seatRepository.existsById(request.seatId())) {
            throw new IllegalArgumentException("Seat not found.");
        }
        if (reservationRepository.existsByScheduleIdAndSeatIdAndStatusIn(
                request.scheduleId(),
                request.seatId(),
                List.of(ReservationStatus.HOLD, ReservationStatus.RESERVED)
        )) {
            throw new IllegalStateException("Seat is not available.");
        }

        Reservation reservation = Reservation.hold(memberId, request.scheduleId(), request.seatId());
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
        if (!seatRepository.existsById(request.seatId())) {
            throw new IllegalArgumentException("Seat not found.");
        }
        if (reservationRepository.existsByScheduleIdAndSeatIdAndStatusIn(
                request.scheduleId(),
                request.seatId(),
                List.of(ReservationStatus.HOLD, ReservationStatus.RESERVED)
        )) {
            throw new IllegalStateException("Seat is not available.");
        }

        Reservation reservation = Reservation.hold(memberId, request.scheduleId(), request.seatId());
        Reservation savedReservation = reservationRepository.save(reservation);

        return ReservationResponse.from(savedReservation);
    }

    public ReservationResponse confirm(Long memberId, Long reservationId) {
        Reservation reservation = reservationRepository.findByIdForUpdate(reservationId)
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));
        validateReservationOwner(memberId, reservation);

        reservation.confirm();
        redisTemplate.delete(holdKey(reservation.getScheduleId(), reservation.getSeatId()));

        return ReservationResponse.from(reservation);
    }

    public ReservationResponse expire(Long memberId, Long reservationId) {
        Reservation reservation = reservationRepository.findByIdForUpdate(reservationId)
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));
        validateReservationOwner(memberId, reservation);

        reservation.expire();
        redisTemplate.delete(holdKey(reservation.getScheduleId(), reservation.getSeatId()));

        return ReservationResponse.from(reservation);
    }

    private String holdKey(Long scheduleId, Long seatId) {
        return "event-ticketing:schedule:%d:seat:%d:hold".formatted(scheduleId, seatId);
    }

    private void validateReservationOwner(Long memberId, Reservation reservation) {
        if (!reservation.getMemberId().equals(memberId)) {
            throw new IllegalArgumentException("Reservation is not owned by member.");
        }
    }
}
