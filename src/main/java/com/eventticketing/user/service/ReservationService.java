package com.eventticketing.user.service;

import java.time.LocalDateTime;
import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.core.reservation.ReservationHoldKeyManager;
import com.eventticketing.core.reservation.ReservationRepository;
import com.eventticketing.core.reservation.ReservationStatus;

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
     *
     * <p>회차 판매 가능 여부도 같은 이유로 SETNX 뒤, 승자의 트랜잭션 안에서 검사한다. SETNX 앞에 두면
     * 패자도 요청마다 DB 조회를 한 번씩 치른다. 대신 마감·비활성 회차에 동시에 몰린 요청 중 패자는
     * 회차 오류가 아니라 SCHEDULE_SEAT_NOT_AVAILABLE을 받고, 승자의 키는 아래 catch에서 정리된다.
     */
    public ReservationResponse holdWithRedis(Long memberId, ReservationHoldRequest request) {
        List<Long> seatIds = request.validatedSeatIds();
        String holdToken = UUID.randomUUID().toString();
        List<Long> acquiredSeatIds = new ArrayList<>();
        try {
            for (Long seatId : seatIds) {
                // Redis 응답 유실(예외·null)에도 내 토큰만 정리할 수 있도록 시도한 키를 먼저 기록한다.
                acquiredSeatIds.add(seatId);
                Boolean acquired = redisTemplate.opsForValue().setIfAbsent(
                        ReservationHoldKeyManager.holdKey(request.scheduleId(), seatId), holdToken, HOLD_TTL);
                if (!Boolean.TRUE.equals(acquired)) {
                    if (Boolean.FALSE.equals(acquired)) {
                        // false는 다른 선점의 키가 이미 있다는 확정 응답이라 내 키가 없다. 패자마다 치르던 정리 왕복을
                        // 생략한다(15,000 burst에서 패자 1건당 Redis 4왕복 중 1회, docs/seat-hold-benchmark.md 3부).
                        // 예외: 클라이언트가 재연결 뒤 같은 SETNX를 재전송해 첫 시도가 성공하고 재시도가 false를
                        // 받으면 내 키가 TTL(5분)까지 남는다. DB 좌석은 바뀌지 않아 중복 선점은 없다.
                        acquiredSeatIds.remove(acquiredSeatIds.size() - 1);
                    }
                    throw new BusinessException(ErrorCode.SCHEDULE_SEAT_NOT_AVAILABLE);
                }
            }
            return transactionTemplate.execute(status -> {
                // 활성 회차·이벤트인지와 판매 마감(시작 시각 경과)을 한 번의 조회로 판정한다. 좌석을 바꾸기 전에 거절한다.
                LocalDateTime startsAt = eventScheduleRepository.findBookableStartsAtById(request.scheduleId())
                        .orElseThrow(() -> new BusinessException(ErrorCode.EVENT_SCHEDULE_NOT_FOUND));
                if (!startsAt.isAfter(LocalDateTime.now())) {
                    throw new BusinessException(ErrorCode.EVENT_SCHEDULE_CLOSED);
                }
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
        // 예약 행을 먼저 잠근다(만료 스케줄러와 같은 순서). confirm(결제 행 → 예약 행)과 같은 예약에서 ms 단위로 겹치면
        // InnoDB가 교착을 즉시 감지해 한쪽을 되돌리며, 그 경우는 409 CONCURRENT_UPDATE("다시 시도")로 안내한다.
        // READY 결제를 FOR UPDATE로 먼저 잡는 순서는 reservation_id 인덱스 유무에 따라 범위 락이 READY 전체로 번질 수 있어 쓰지 않는다.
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

    /** 이 회차에서 내가 가진 선점(HOLD) 예약. 이벤트 화면의 "내 선점" 패널과 선점 취소 버튼이 쓴다. */
    @Transactional(readOnly = true)
    public List<ReservationSummaryResponse> getMyHolds(Long memberId, Long scheduleId) {
        List<Reservation> holds = reservationRepository.findAllByMemberIdAndScheduleIdAndStatusOrderByCreatedAtDesc(
                memberId, scheduleId, ReservationStatus.HOLD);
        Map<Long, ReservationDisplay> displays = reservationDisplayResolver.resolve(holds);
        return holds.stream()
                .map(reservation -> ReservationSummaryResponse.of(reservation, displays.get(reservation.getId())))
                .toList();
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
