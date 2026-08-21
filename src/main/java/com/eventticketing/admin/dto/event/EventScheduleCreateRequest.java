package com.eventticketing.admin.dto.event;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Builder;

import java.time.LocalDateTime;

@Builder
public record EventScheduleCreateRequest(
        @NotNull(message = "eventId is required") Long eventId,
        @NotNull(message = "startsAt is required") LocalDateTime startsAt,
        @NotNull(message = "endsAt is required") LocalDateTime endsAt,
        @NotNull(message = "defaultPrice is required")
        @Positive(message = "defaultPrice must be positive") Long defaultPrice
) {
}
