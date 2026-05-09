package com.seatflow.seatflow.domain.reservation;

import com.seatflow.seatflow.global.config.jpa.BaseEntity;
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

    private Long seatId;

    @Enumerated(EnumType.STRING)
    private ReservationStatus status;

    private LocalDateTime startAt;

    private LocalDateTime endAt;

    private LocalDateTime holdExpiredAt;

    @Builder
    private Reservation(
            Long memberId,
            Long seatId,
            ReservationStatus status,
            LocalDateTime startAt,
            LocalDateTime endAt,
            LocalDateTime holdExpiredAt
    ) {
        this.memberId = memberId;
        this.seatId = seatId;
        this.status = status;
        this.startAt = startAt;
        this.endAt = endAt;
        this.holdExpiredAt = holdExpiredAt;
    }

    public static Reservation hold(Long memberId, Long seatId) {
        return Reservation.builder()
                .memberId(memberId)
                .seatId(seatId)
                .status(ReservationStatus.HOLD)
                .holdExpiredAt(LocalDateTime.now().plusMinutes(5))
                .build();
    }

    public void confirm(LocalDateTime startAt, LocalDateTime endAt) {
        if (this.status != ReservationStatus.HOLD) {
            throw new IllegalStateException("Only hold reservation can be confirmed.");
        }
        if (!startAt.isBefore(endAt)) {
            throw new IllegalArgumentException("Reservation startAt must be before endAt.");
        }
        if (this.holdExpiredAt.isBefore(LocalDateTime.now())) {
            throw new IllegalStateException("Reservation hold has expired.");
        }
        this.startAt = startAt;
        this.endAt = endAt;
        this.status = ReservationStatus.RESERVED;
    }

    public void expire() {
        if (this.status != ReservationStatus.HOLD) {
            throw new IllegalStateException("Only hold reservation can be expired.");
        }
        this.status = ReservationStatus.EXPIRED;
    }
}
