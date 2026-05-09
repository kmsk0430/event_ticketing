package com.seatflow.seatflow.domain.reservation;

import com.seatflow.seatflow.domain.member.MemberRepository;
import com.seatflow.seatflow.domain.seat.Seat;
import com.seatflow.seatflow.domain.seat.SeatRepository;
import com.seatflow.seatflow.domain.seat.SeatStatus;
import com.seatflow.seatflow.dto.reservation.ReservationConfirmRequest;
import com.seatflow.seatflow.dto.reservation.ReservationHoldRequest;
import com.seatflow.seatflow.dto.reservation.ReservationResponse;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Service
@RequiredArgsConstructor
@Transactional
public class ReservationService {

    private static final Duration HOLD_TTL = Duration.ofMinutes(5);

    private final ReservationRepository reservationRepository;
    private final MemberRepository memberRepository;
    private final SeatRepository seatRepository;
    private final StringRedisTemplate redisTemplate;

    public ReservationResponse holdWithConditionalUpdate(Long memberId, ReservationHoldRequest request) {
        if (!memberRepository.existsById(memberId)) {
            throw new IllegalArgumentException("Member not found.");
        }

        int holdCount = seatRepository.holdIfAvailable(request.seatId(), SeatStatus.AVAILABLE, SeatStatus.HOLD);
        if (holdCount == 0) {

            if (!seatRepository.existsById(request.seatId())) {
                throw new IllegalArgumentException("Seat not found.");
            }

            throw new IllegalStateException("Seat is not available.");
        }

        Reservation reservation = Reservation.hold(memberId, request.seatId());
        Reservation savedReservation = reservationRepository.save(reservation);

        return ReservationResponse.from(savedReservation);
    }

    public ReservationResponse holdWithRedis(Long memberId, ReservationHoldRequest request) {
        String holdKey = holdKey(request.seatId());
        Boolean acquired = redisTemplate.opsForValue()
                .setIfAbsent(holdKey, String.valueOf(memberId), HOLD_TTL);

        if (!Boolean.TRUE.equals(acquired)) {
            throw new IllegalStateException("Seat is not available.");
        }

        try {
            if (!memberRepository.existsById(memberId)) {
                throw new IllegalArgumentException("Member not found.");
            }

            int holdCount = seatRepository.holdIfAvailable(request.seatId(), SeatStatus.AVAILABLE, SeatStatus.HOLD);
            if (holdCount == 0) {

                if (!seatRepository.existsById(request.seatId())) {
                    throw new IllegalArgumentException("Seat not found.");
                }

                throw new IllegalStateException("Seat is not available.");
            }

            Reservation reservation = Reservation.hold(memberId, request.seatId());
            Reservation savedReservation = reservationRepository.save(reservation);

            return ReservationResponse.from(savedReservation);
        } catch (IllegalArgumentException exception) {
            redisTemplate.delete(holdKey);
            throw exception;
        }
    }

    public ReservationResponse holdWithPessimisticLock(Long memberId, ReservationHoldRequest request) {
        if (!memberRepository.existsById(memberId)) {
            throw new IllegalArgumentException("Member not found.");
        }

        Seat seat = seatRepository.findByIdForUpdate(request.seatId())
                .orElseThrow(() -> new IllegalArgumentException("Seat not found."));

        if (seat.getStatus() != SeatStatus.AVAILABLE) {
            throw new IllegalStateException("Seat is not available.");
        }

        seat.hold();

        Reservation reservation = Reservation.hold(memberId, request.seatId());
        Reservation savedReservation = reservationRepository.save(reservation);

        return ReservationResponse.from(savedReservation);
    }

    public ReservationResponse confirm(Long memberId, Long reservationId, ReservationConfirmRequest request) {
        Reservation reservation = reservationRepository.findByIdForUpdate(reservationId)
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));
        validateReservationOwner(memberId, reservation);

        Seat seat = seatRepository.findByIdForUpdate(reservation.getSeatId())
                .orElseThrow(() -> new IllegalArgumentException("Seat not found."));

        reservation.confirm(request.startAt(), request.endAt());
        seat.reserve();

        return ReservationResponse.from(reservation);
    }

    public ReservationResponse expire(Long memberId, Long reservationId) {
        Reservation reservation = reservationRepository.findByIdForUpdate(reservationId)
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));
        validateReservationOwner(memberId, reservation);

        Seat seat = seatRepository.findByIdForUpdate(reservation.getSeatId())
                .orElseThrow(() -> new IllegalArgumentException("Seat not found."));

        reservation.expire();
        seat.available();

        return ReservationResponse.from(reservation);
    }

    private String holdKey(Long seatId) {
        return "seatflow:seat:%d:hold".formatted(seatId);
    }

    private void validateReservationOwner(Long memberId, Reservation reservation) {
        if (!reservation.getMemberId().equals(memberId)) {
            throw new IllegalArgumentException("Reservation is not owned by member.");
        }
    }
}
