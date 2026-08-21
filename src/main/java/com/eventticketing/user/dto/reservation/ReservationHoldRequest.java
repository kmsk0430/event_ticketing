package com.eventticketing.user.dto.reservation;

import jakarta.validation.constraints.NotNull;
import lombok.Builder;

@Builder
public record ReservationHoldRequest(
        @NotNull(message = "scheduleId is required") Long scheduleId,
        @NotNull(message = "scheduleSeatId is required") Long scheduleSeatId
) {
}
