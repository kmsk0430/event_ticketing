package com.seatflow.seatflow.dto.reservation;

import com.seatflow.seatflow.domain.reservation.Reservation;
import com.seatflow.seatflow.domain.reservation.ReservationStatus;

import java.time.LocalDateTime;

public record ReservationResponse(
        Long id,
        Long memberId,
        Long seatId,
        ReservationStatus status,
        LocalDateTime startAt,
        LocalDateTime endAt,
        LocalDateTime holdExpiredAt
) {

    public static ReservationResponse from(Reservation reservation) {
        return new ReservationResponse(
                reservation.getId(),
                reservation.getMemberId(),
                reservation.getSeatId(),
                reservation.getStatus(),
                reservation.getStartAt(),
                reservation.getEndAt(),
                reservation.getHoldExpiredAt()
        );
    }
}
