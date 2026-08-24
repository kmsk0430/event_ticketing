package com.eventticketing.admin.dto.event;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

public record EventScheduleUpdateRequest(
        @NotNull(message = "startsAt is required") LocalDateTime startsAt,
        @NotNull(message = "endsAt is required") LocalDateTime endsAt
) {
}
