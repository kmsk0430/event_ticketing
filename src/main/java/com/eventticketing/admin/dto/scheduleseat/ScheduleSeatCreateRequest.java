package com.eventticketing.admin.dto.scheduleseat;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Builder;

@Builder
public record ScheduleSeatCreateRequest(
        @NotNull(message = "scheduleId is required") Long scheduleId,
        @NotNull(message = "venueSeatId is required") Long venueSeatId,
        @NotNull(message = "price is required")
        @Positive(message = "price must be positive") Long price
) {
}
