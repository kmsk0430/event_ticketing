package com.eventticketing.dto.scheduleseat;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;

@Builder
public record ScheduleSeatCreateRequest(
        @NotNull(message = "scheduleId is required") Long scheduleId,
        @NotNull(message = "venueSeatId is required") Long venueSeatId
) {
}
