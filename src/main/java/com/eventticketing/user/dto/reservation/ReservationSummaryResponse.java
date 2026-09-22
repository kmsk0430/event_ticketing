package com.eventticketing.user.dto.reservation;

import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.core.reservation.ReservationStatus;
import com.eventticketing.core.venue.VenueSeatType;

import java.time.LocalDateTime;
import java.util.List;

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
        List<Long> scheduleSeatIds,
        String section,
        String rowName,
        String seatNumber,
        VenueSeatType seatType,
        List<String> seatLabels
) {
    // 단일 좌석 호출자 호환용. scheduleSeatIds는 대표 좌석 하나, seatLabels는 빈 목록으로 채운다.
    public ReservationSummaryResponse(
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
        this(id, status, holdExpiredAt, scheduleId, scheduleStartsAt, eventTitle, scheduleSeatId,
                List.of(scheduleSeatId), section, rowName, seatNumber, seatType, List.of());
    }

    public static ReservationSummaryResponse of(Reservation reservation, ReservationDisplay display) {
        return new ReservationSummaryResponse(
                reservation.getId(),
                reservation.getStatus(),
                reservation.getHoldExpiredAt(),
                reservation.getScheduleId(),
                display == null ? null : display.scheduleStartsAt(),
                display == null ? null : display.eventTitle(),
                reservation.getScheduleSeatId(),
                reservation.getScheduleSeatIds(),
                display == null ? null : display.section(),
                display == null ? null : display.rowName(),
                display == null ? null : display.seatNumber(),
                display == null ? null : display.seatType(),
                display == null ? List.of() : display.seatLabels()
        );
    }
}
