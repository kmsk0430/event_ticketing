package com.eventticketing.user.dto.reservation;

import com.eventticketing.core.venue.VenueSeatType;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 예약 기반 목록 화면(내 예약, 내 결제)에서 필요한 표시용 정보다.
 * 예약/결제 엔티티는 id만 들고 있으므로, 조회 시점에 이벤트·회차·좌석을 조합해 채운다.
 */
public record ReservationDisplay(
        String eventTitle,
        LocalDateTime scheduleStartsAt,
        String section,
        String rowName,
        String seatNumber,
        VenueSeatType seatType,
        List<String> seatLabels
) {
    // 다중 좌석 도입 이전 호출자 호환용. seatLabels는 빈 목록으로 채운다.
    public ReservationDisplay(
            String eventTitle,
            LocalDateTime scheduleStartsAt,
            String section,
            String rowName,
            String seatNumber,
            VenueSeatType seatType
    ) {
        this(eventTitle, scheduleStartsAt, section, rowName, seatNumber, seatType, List.of());
    }

}
