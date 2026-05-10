package com.eventticketing.domain.reservation;

import com.eventticketing.global.config.jpa.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Reservation extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long memberId;

    private Long scheduleId;

    private Long seatId;

    @Enumerated(EnumType.STRING)
    private ReservationStatus status;

    private LocalDateTime holdExpiredAt;

    @Builder
    private Reservation(
            Long memberId,
            Long scheduleId,
            Long seatId,
            ReservationStatus status,
            LocalDateTime holdExpiredAt
    ) {
        this.memberId = memberId;
        this.scheduleId = scheduleId;
        this.seatId = seatId;
        this.status = status;
        this.holdExpiredAt = holdExpiredAt;
    }

    public static Reservation hold(Long memberId, Long scheduleId, Long seatId) {
        return Reservation.builder()
                .memberId(memberId)
                .scheduleId(scheduleId)
                .seatId(seatId)
                .status(ReservationStatus.HOLD)
                .holdExpiredAt(LocalDateTime.now().plusMinutes(5))
                .build();
    }

    public void confirm() {
        if (this.status != ReservationStatus.HOLD) {
            throw new IllegalStateException("Only hold reservation can be confirmed.");
        }
        if (this.holdExpiredAt.isBefore(LocalDateTime.now())) {
            throw new IllegalStateException("Reservation hold has expired.");
        }
        this.status = ReservationStatus.RESERVED;
    }

    public void expire() {
        if (this.status != ReservationStatus.HOLD) {
            throw new IllegalStateException("Only hold reservation can be expired.");
        }
        this.status = ReservationStatus.EXPIRED;
    }
}
