package com.eventticketing.user.service;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.core.reservation.ReservationHoldKeyManager;
import com.eventticketing.core.reservation.ReservationRepository;

import com.eventticketing.core.payment.PaymentRepository;
import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeatStatus;
import com.eventticketing.user.dto.reservation.ReservationDisplay;
import com.eventticketing.user.dto.reservation.ReservationHoldRequest;
import com.eventticketing.user.dto.reservation.ReservationResponse;
import com.eventticketing.user.dto.reservation.ReservationSummaryResponse;
import com.eventticketing.global.response.PageResponse;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ReservationService {

    private static final Duration HOLD_TTL = Duration.ofMinutes(5);

    private final ReservationRepository reservationRepository;
    private final ScheduleSeatRepository scheduleSeatRepository;
    private final EventScheduleRepository eventScheduleRepository;
    private final StringRedisTemplate redisTemplate;
    private final PaymentRepository paymentRepository;
    private final ReservationDisplayResolver reservationDisplayResolver;
    private final ReservationHoldKeyManager reservationHoldKeyManager;
    private final TransactionTemplate transactionTemplate;

    /**
     * Redis 선점은 트랜잭션 밖에서 시작한다. 클래스 레벨 {@code @Transactional}이던 시절에는
     * SETNX에서 즉시 탈락하는 패자도 트랜잭션 진입 비용(DB 커넥션 획득)을 치렀고, 15,000 동시
     * 요청 측정에서 패자들이 커넥션 풀을 포화시키는 것이 실측됐다(hikaricp pending 875,
     * docs/seat-hold-benchmark.md). 선점 승자만 DB 트랜잭션(좌석 전이 + 예약 저장)을 연다.
     */
    public ReservationResponse holdWithRedis(Long memberId, ReservationHoldRequest request) {
        if (!eventScheduleRepository.existsBookableById(request.scheduleId())) {
            throw new BusinessException(ErrorCode.EVENT_SCHEDULE_NOT_FOUND);
        }
        List<Long> seatIds = request.validatedSeatIds();
        String holdToken = UUID.randomUUID().toString();
        List<Long> acquiredSeatIds = new ArrayList<>();
        try {
            for (Long seatId : seatIds) {
                // Redis 응답 유실에도 내 토큰만 정리할 수 있도록 시도한 키를 기록한다.
                acquiredSeatIds.add(seatId);
                Boolean acquired = redisTemplate.opsForValue().setIfAbsent(
                        ReservationHoldKeyManager.holdKey(request.scheduleId(), seatId), holdToken, HOLD_TTL);
                if (!Boolean.TRUE.equals(acquired)) {
                    throw new BusinessException(ErrorCode.SCHEDULE_SEAT_NOT_AVAILABLE);
                }
            }
            return transactionTemplate.execute(status -> {
                for (Long seatId : seatIds) {
                    int updated = scheduleSeatRepository.holdIfAvailable(
                            seatId, request.scheduleId(), ScheduleSeatStatus.AVAILABLE, ScheduleSeatStatus.HOLD);
                    if (updated == 0) {
                        if (!scheduleSeatRepository.existsById(seatId)) {
                            throw new BusinessException(ErrorCode.SCHEDULE_SEAT_NOT_FOUND);
                        }
                        if (!scheduleSeatRepository.existsByIdAndScheduleId(seatId, request.scheduleId())) {
                            throw new BusinessException(ErrorCode.SCHEDULE_SEAT_MISMATCH);
                        }
                        throw new BusinessException(ErrorCode.SCHEDULE_SEAT_NOT_AVAILABLE);
                    }
                }
                Reservation reservation = Reservation.holdSeats(memberId, request.scheduleId(), seatIds, holdToken);
                return ReservationResponse.from(reservationRepository.save(reservation));
            });
        } catch (RuntimeException exception) {
            for (Long seatId : acquiredSeatIds) {
                try {
                    reservationHoldKeyManager.deleteIfOwned(request.scheduleId(), seatId, holdToken);
                } catch (RuntimeException cleanupFailure) {
                    exception.addSuppressed(cleanupFailure);
                }
            }
            throw exception;
        }
    }

    @Transactional
    public ReservationResponse confirmPaid(Long memberId, Long reservationId) {
        Reservation reservation = reservationRepository.findByIdAndMemberIdForUpdate(reservationId, memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESERVATION_NOT_FOUND));

        completePaidReservation(reservation);

        return ReservationResponse.from(reservation);
    }

    @Transactional
    public PageResponse<ReservationSummaryResponse> getMyReservations(Long memberId, Pageable pageable) {
        Page<Reservation> reservations = reservationRepository.findAllByMemberId(memberId, pageable);
        Map<Long, ReservationDisplay> displays = reservationDisplayResolver.resolve(reservations.getContent());

        return PageResponse.from(
                reservations.map(reservation ->
                        ReservationSummaryResponse.of(reservation, displays.get(reservation.getId())))
        );
    }

    @Transactional
    public ReservationResponse getReservation(Long memberId, Long reservationId) {
        Reservation reservation = reservationRepository.findByIdAndMemberId(reservationId, memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESERVATION_NOT_FOUND));

        return ReservationResponse.from(reservation);
    }

    @Transactional
    public ReservationResponse cancel(Long memberId, Long reservationId) {
        Reservation reservation = reservationRepository.findByIdAndMemberIdForUpdate(reservationId, memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESERVATION_NOT_FOUND));

        reservation.cancelHold();
        cancelReadyPayments(reservation.getId());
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
