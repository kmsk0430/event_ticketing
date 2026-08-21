package com.eventticketing.user.dto.reservation;

import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.core.reservation.ReservationStatus;

import java.time.LocalDateTime;

public record ReservationResponse(
        Long id,
        Long memberId,
        Long scheduleId,
        Long scheduleSeatId,
        ReservationStatus status,
        LocalDateTime holdExpiredAt
) {

    public static ReservationResponse from(Reservation reservation) {
        return new ReservationResponse(
                reservation.getId(),
                reservation.getMemberId(),
                reservation.getScheduleId(),
                reservation.getScheduleSeatId(),
                reservation.getStatus(),
                reservation.getHoldExpiredAt()
        );
    }
}
