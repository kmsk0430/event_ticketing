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
                .holdExpiredAt(LocalDateTime.now().plusMinutes(5))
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
