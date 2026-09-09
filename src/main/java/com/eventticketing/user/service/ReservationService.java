package com.eventticketing.user.service;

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
            throw new IllegalArgumentException("Event schedule not found.");
        }
        String holdKey = ReservationHoldKeyManager.holdKey(request.scheduleId(), request.scheduleSeatId());
        // 키 값은 이 선점의 소유권 토큰이다. 해제 시 값이 일치할 때만 지워 남의 새 키를 지우지 않는다.
        String holdToken = UUID.randomUUID().toString();
        Boolean acquired = redisTemplate.opsForValue()
                .setIfAbsent(holdKey, holdToken, HOLD_TTL);

        if (!Boolean.TRUE.equals(acquired)) {
            throw new IllegalStateException("Schedule seat is not available.");
        }

        try {
            return transactionTemplate.execute(status -> {
                int updated = scheduleSeatRepository.holdIfAvailable(
                        request.scheduleSeatId(),
                        request.scheduleId(),
                        ScheduleSeatStatus.AVAILABLE,
                        ScheduleSeatStatus.HOLD
                );
                if (updated == 0) {
                    throw new IllegalStateException("Schedule seat is not available.");
                }

                Reservation reservation = Reservation.hold(
                        memberId, request.scheduleId(), request.scheduleSeatId(), holdToken);
                Reservation savedReservation = reservationRepository.save(reservation);

                return ReservationResponse.from(savedReservation);
            });
        } catch (RuntimeException exception) {
            reservationHoldKeyManager.deleteIfOwned(request.scheduleId(), request.scheduleSeatId(), holdToken);
            throw exception;
        }
    }

    @Transactional
    public ReservationResponse confirmPaid(Long memberId, Long reservationId) {
        Reservation reservation = reservationRepository.findByIdAndMemberIdForUpdate(reservationId, memberId)
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));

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
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));

        return ReservationResponse.from(reservation);
    }

    @Transactional
    public ReservationResponse cancel(Long memberId, Long reservationId) {
        Reservation reservation = reservationRepository.findByIdAndMemberIdForUpdate(reservationId, memberId)
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));

        reservation.cancelHold();
        ScheduleSeat scheduleSeat = scheduleSeatRepository.findByIdForUpdate(reservation.getScheduleSeatId())
                .orElseThrow(() -> new IllegalArgumentException("Schedule seat not found."));
        scheduleSeat.available();
        cancelReadyPayments(reservation.getId());
        reservationHoldKeyManager.deleteAfterCommit(
                reservation.getScheduleId(),
                reservation.getScheduleSeatId(),
                reservation.getHoldToken()
        );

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
                reservation.getScheduleSeatId(),
                reservation.getHoldToken()
        );
    }
}
