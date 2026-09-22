package com.eventticketing.user.dto.reservation;

import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.core.reservation.ReservationStatus;

import java.time.LocalDateTime;
import java.util.List;

public record ReservationResponse(
        Long id,
        Long memberId,
        Long scheduleId,
        Long scheduleSeatId,
        List<Long> scheduleSeatIds,
        ReservationStatus status,
        LocalDateTime holdExpiredAt
) {
    // 단일 좌석 호출자 호환용. scheduleSeatIds는 대표 좌석 하나로 채운다.
    public ReservationResponse(
            Long id,
            Long memberId,
            Long scheduleId,
            Long scheduleSeatId,
            ReservationStatus status,
            LocalDateTime holdExpiredAt
    ) {
        this(id, memberId, scheduleId, scheduleSeatId, List.of(scheduleSeatId), status, holdExpiredAt);
    }

    public static ReservationResponse from(Reservation reservation) {
        return new ReservationResponse(
                reservation.getId(),
                reservation.getMemberId(),
                reservation.getScheduleId(),
                reservation.getScheduleSeatId(),
                reservation.getScheduleSeatIds(),
                reservation.getStatus(),
                reservation.getHoldExpiredAt()
        );
    }
}
