package com.eventticketing.user.dto.reservation;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;

import jakarta.validation.constraints.NotNull;
import lombok.Builder;
import java.util.List;

@Builder
public record ReservationHoldRequest(
        @NotNull(message = "scheduleId is required") Long scheduleId,
        Long scheduleSeatId,
        List<Long> scheduleSeatIds
) {
    // 단일 좌석 호출자 호환용.
    public ReservationHoldRequest(Long scheduleId, Long scheduleSeatId) {
        this(scheduleId, scheduleSeatId, null);
    }

    public List<Long> validatedSeatIds() {
        if (scheduleSeatId != null && scheduleSeatIds != null) {
            throw new BusinessException(ErrorCode.INVALID_SEAT_SELECTION, "Specify scheduleSeatIds or scheduleSeatId, not both.");
        }
        List<Long> ids = scheduleSeatIds != null ? scheduleSeatIds
                : scheduleSeatId == null ? List.of() : List.of(scheduleSeatId);
        if (ids.isEmpty() || ids.size() > 10 || ids.stream().anyMatch(id -> id == null || id <= 0)
                || ids.stream().distinct().count() != ids.size()) {
            throw new BusinessException(ErrorCode.INVALID_SEAT_SELECTION);
        }
        return ids.stream().sorted().toList();
    }
}
