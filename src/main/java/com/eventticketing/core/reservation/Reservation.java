package com.eventticketing.core.reservation;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.global.config.jpa.BaseEntity;
import com.eventticketing.global.config.jpa.EnumConverters;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.BatchSize;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(indexes = {
        @Index(name = "idx_reservation_schedule_seat_status", columnList = "schedule_id, schedule_seat_id, status"),
        @Index(name = "idx_reservation_status_hold_expired_at", columnList = "status, hold_expired_at"),
        @Index(name = "idx_reservation_member_created_at", columnList = "member_id, created_at")
})
public class Reservation extends BaseEntity {

    /** 선점 1회의 길이. 결제 준비에 들어가면 이 길이로 다시 채운다. */
    public static final int HOLD_MINUTES = 5;
    /** 연장을 포함한 총 선점 시간의 상한. 생성 시각 기준이며 넘기지 않는다. */
    public static final int MAX_HOLD_MINUTES = 10;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long memberId;

    private Long scheduleId;

    // 기존 단일 좌석 예약과 API의 호환용 대표 좌석. 새 예약의 전체 좌석은 seatIds에 저장한다.
    private Long scheduleSeatId;

    @ElementCollection
    @CollectionTable(name = "reservation_seat", joinColumns = @JoinColumn(name = "reservation_id"),
            uniqueConstraints = @UniqueConstraint(name = "uk_reservation_seat", columnNames = {"reservation_id", "schedule_seat_id"}),
            indexes = @Index(name = "idx_reservation_seat_seat", columnList = "schedule_seat_id"))
    @Column(name = "schedule_seat_id", nullable = false)
    @BatchSize(size = 100)
    @Getter(AccessLevel.NONE)
    private List<Long> seatIds = new ArrayList<>();

    public List<Long> getScheduleSeatIds() {
        return seatIds.isEmpty() ? List.of(scheduleSeatId) : seatIds.stream().sorted().toList();
    }

    public static Reservation holdSeats(Long memberId, Long scheduleId, List<Long> ids, String holdToken) {
        if (ids == null || ids.isEmpty() || ids.stream().anyMatch(id -> id == null || id <= 0)
                || ids.stream().distinct().count() != ids.size()) {
            throw new BusinessException(ErrorCode.INVALID_SEAT_SELECTION, "Valid distinct schedule seat IDs are required.");
        }
        List<Long> sorted = ids.stream().sorted().toList();
        Reservation reservation = hold(memberId, scheduleId, sorted.get(0), holdToken);
        reservation.seatIds.addAll(sorted);
        return reservation;
    }

    @Convert(converter = EnumConverters.ReservationStatusConverter.class)
    @Column(length = 30)
    private ReservationStatus status;

    private LocalDateTime holdExpiredAt;

    /**
     * Redis 선점 키의 값으로 저장한 소유권 토큰. 해제 경로는 이 값이 Redis 값과 일치할 때만 키를 지운다.
     * Redis를 거치지 않는 비교용 선점과 토큰 도입 이전 예약은 null이며, 그 경우 키 삭제를 건너뛰고 TTL에 맡긴다.
     */
    @Column(length = 36)
    private String holdToken;

    @Builder
    private Reservation(
            Long memberId,
            Long scheduleId,
            Long scheduleSeatId,
            ReservationStatus status,
            LocalDateTime holdExpiredAt,
            String holdToken
    ) {
        this.memberId = memberId;
        this.scheduleId = scheduleId;
        this.scheduleSeatId = scheduleSeatId;
        this.status = status;
        this.holdExpiredAt = holdExpiredAt;
        this.holdToken = holdToken;
    }

    public static Reservation hold(Long memberId, Long scheduleId, Long scheduleSeatId) {
        return hold(memberId, scheduleId, scheduleSeatId, null);
    }

    public static Reservation hold(Long memberId, Long scheduleId, Long scheduleSeatId, String holdToken) {
        return Reservation.builder()
                .memberId(memberId)
                .scheduleId(scheduleId)
                .scheduleSeatId(scheduleSeatId)
                .status(ReservationStatus.HOLD)
                .holdExpiredAt(LocalDateTime.now().plusMinutes(HOLD_MINUTES))
                .holdToken(holdToken)
                .build();
    }

    public void confirmPaid() {
        if (this.status != ReservationStatus.PAYMENT_PENDING) {
            throw new BusinessException(ErrorCode.RESERVATION_STATE_INVALID, "Only payment pending reservation can be confirmed.");
        }
        this.status = ReservationStatus.RESERVED;
    }

    public void expire() {
        if (this.status != ReservationStatus.HOLD) {
            throw new BusinessException(ErrorCode.RESERVATION_STATE_INVALID, "Only hold reservation can be expired.");
        }
        this.status = ReservationStatus.EXPIRED;
    }

    public void cancelHold() {
        if (this.status != ReservationStatus.HOLD) {
            throw new BusinessException(ErrorCode.RESERVATION_NOT_CANCELABLE);
        }
        this.status = ReservationStatus.CANCELED;
    }

    public void cancelAfterPaymentFailure() {
        if (this.status != ReservationStatus.HOLD && this.status != ReservationStatus.PAYMENT_PENDING) {
            throw new BusinessException(ErrorCode.RESERVATION_STATE_INVALID, "Only hold or payment pending reservation can be canceled after payment failure.");
        }
        this.status = ReservationStatus.CANCELED;
    }

    public void refund() {
        validateRefundable();
        this.status = ReservationStatus.REFUNDED;
    }

    public void validateRefundable() {
        if (this.status != ReservationStatus.RESERVED) {
            throw new BusinessException(ErrorCode.RESERVATION_NOT_REFUNDABLE);
        }
    }

    public boolean isHoldExpired(LocalDateTime now) {
        return this.status == ReservationStatus.HOLD && this.holdExpiredAt.isBefore(now);
    }

    public void validatePayable() {
        // 스케줄러가 상태를 바꾸기 전후 모두 같은 만료 원인을 안내한다.
        if (this.status == ReservationStatus.EXPIRED) {
            throw new BusinessException(ErrorCode.RESERVATION_HOLD_EXPIRED);
        }
        if (this.status != ReservationStatus.HOLD) {
            throw new BusinessException(ErrorCode.RESERVATION_NOT_PAYABLE);
        }
        if (this.holdExpiredAt.isBefore(LocalDateTime.now())) {
            throw new BusinessException(ErrorCode.RESERVATION_HOLD_EXPIRED);
        }
    }

    /**
     * 결제 준비에 처음 들어갈 때 선점 만료를 현재 만료 시각 기준으로 5분 늘린다. 결제창을 여는 동안 만료되는 일을 줄이려는 것이다.
     * "지금 + 5분"으로 다시 채우는 방식은 선점 직후에 누르면 몇 초밖에 돌려받지 못해 의미가 없어서, 남은 시간에 5분을 더하는 방식을 쓴다.
     * 이미 연장된 선점(만료 시각이 생성 + 5분보다 뒤)은 다시 늘리지 않으므로 결제 준비를 반복해 눌러도 시간이 계속 차지 않는다.
     * 판정의 +1초 여유는 createdAt(감사 리스너, ms)과 holdExpiredAt(생성 직전 계산) 사이의 ms 차이와 DB datetime 초 단위 절삭을 흡수한다.
     * createdAt이 없으면(SQL로 넣은 행, 영속화 전 엔티티) 연장 여부를 판정할 수 없으므로 연장하지 않는다.
     * 총 선점 시간은 생성 시각 기준 10분을 넘지 않는다. 새 만료 시각을 돌려준다.
     */
    public LocalDateTime extendHoldForPayment(LocalDateTime now) {
        validatePayable();
        LocalDateTime createdAt = getCreatedAt();
        if (createdAt == null) {
            return this.holdExpiredAt;
        }
        if (this.holdExpiredAt.isAfter(createdAt.plusMinutes(HOLD_MINUTES).plusSeconds(1))) {
            return this.holdExpiredAt;
        }
        LocalDateTime cap = createdAt.plusMinutes(MAX_HOLD_MINUTES);
        // 만료가 이미 지난 경우는 validatePayable이 막았으므로 현재 만료(>= now)에 더한다.
        LocalDateTime candidate = this.holdExpiredAt.isAfter(now) ? this.holdExpiredAt.plusMinutes(HOLD_MINUTES) : now.plusMinutes(HOLD_MINUTES);
        this.holdExpiredAt = candidate.isAfter(cap) ? cap : candidate;
        return this.holdExpiredAt;
    }

    public void paymentPending() {
        validatePayable();
        this.status = ReservationStatus.PAYMENT_PENDING;
    }

    public void paymentFail() {
        if (this.status != ReservationStatus.PAYMENT_PENDING) {
            throw new BusinessException(ErrorCode.RESERVATION_STATE_INVALID, "Only payment pending reservation can fail payment.");
        }
        this.status = ReservationStatus.HOLD;
    }
}
