package com.eventticketing.dto.event;

import jakarta.validation.constraints.NotNull;
import lombok.Builder;

import java.time.LocalDateTime;

@Builder
public record EventScheduleCreateRequest(
        @NotNull(message = "eventId is required") Long eventId,
        @NotNull(message = "startsAt is required") LocalDateTime startsAt,
        @NotNull(message = "endsAt is required") LocalDateTime endsAt
) {
}
