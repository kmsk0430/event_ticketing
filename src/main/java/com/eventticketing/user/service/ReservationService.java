package com.eventticketing.user.service;

import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.core.reservation.ReservationHoldKeyManager;
import com.eventticketing.core.reservation.ReservationRepository;

import com.eventticketing.core.payment.PaymentRepository;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeatStatus;
import com.eventticketing.user.dto.reservation.ReservationDisplay;
import com.eventticketing.user.dto.reservation.ReservationHoldRequest;
import com.eventticketing.user.dto.reservation.ReservationResponse;
import com.eventticketing.user.dto.reservation.ReservationSummaryResponse;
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
    private final ScheduleSeatRepository scheduleSeatRepository;
    private final StringRedisTemplate redisTemplate;
    private final PaymentRepository paymentRepository;
    private final ReservationDisplayResolver reservationDisplayResolver;
    private final ReservationHoldKeyManager reservationHoldKeyManager;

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

        reservation.cancelHold();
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

    private void completePaidReservation(Reservation reservation) {
        reservation.confirmPaid();
        ScheduleSeat scheduleSeat = scheduleSeatRepository.findByIdForUpdate(reservation.getScheduleSeatId())
                .orElseThrow(() -> new IllegalArgumentException("Schedule seat not found."));
        scheduleSeat.reserve();
        reservationHoldKeyManager.deleteAfterCommit(
                reservation.getScheduleId(),
                reservation.getScheduleSeatId()
        );
    }

    private String holdKey(Long scheduleId, Long scheduleSeatId) {
        return "event-ticketing:schedule:%d:schedule-seat:%d:hold".formatted(scheduleId, scheduleSeatId);
    }

}
