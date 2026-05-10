package com.eventticketing.dto.reservation;

import com.eventticketing.domain.reservation.Reservation;
import com.eventticketing.domain.reservation.ReservationStatus;

import java.time.LocalDateTime;

public record ReservationResponse(
        Long id,
        Long memberId,
        Long scheduleId,
        Long seatId,
        ReservationStatus status,
        LocalDateTime holdExpiredAt
) {

    public static ReservationResponse from(Reservation reservation) {
        return new ReservationResponse(
                reservation.getId(),
                reservation.getMemberId(),
                reservation.getScheduleId(),
                reservation.getSeatId(),
                reservation.getStatus(),
                reservation.getHoldExpiredAt()
        );
    }
}
