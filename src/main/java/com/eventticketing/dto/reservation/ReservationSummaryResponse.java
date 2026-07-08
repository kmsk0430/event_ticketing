package com.eventticketing.dto.reservation;

import com.eventticketing.domain.reservation.Reservation;
import com.eventticketing.domain.reservation.ReservationStatus;
import com.eventticketing.domain.venue.VenueSeatType;

import java.time.LocalDateTime;

/**
 * 내 예약 목록 화면용 응답. 예약 상태/타이머에 더해 이벤트·회차·좌석 표시 정보를 함께 담는다.
 * 선점(hold)/취소/상세는 hot path를 가볍게 유지하기 위해 기존 {@link ReservationResponse}를 그대로 쓴다.
 */
public record ReservationSummaryResponse(
        Long id,
        ReservationStatus status,
        LocalDateTime holdExpiredAt,
        Long scheduleId,
        LocalDateTime scheduleStartsAt,
        String eventTitle,
        Long scheduleSeatId,
        String section,
        String rowName,
        String seatNumber,
        VenueSeatType seatType
) {

    public static ReservationSummaryResponse of(Reservation reservation, ReservationDisplay display) {
        return new ReservationSummaryResponse(
                reservation.getId(),
                reservation.getStatus(),
                reservation.getHoldExpiredAt(),
                reservation.getScheduleId(),
                display == null ? null : display.scheduleStartsAt(),
                display == null ? null : display.eventTitle(),
                reservation.getScheduleSeatId(),
                display == null ? null : display.section(),
                display == null ? null : display.rowName(),
                display == null ? null : display.seatNumber(),
                display == null ? null : display.seatType()
        );
    }
}
