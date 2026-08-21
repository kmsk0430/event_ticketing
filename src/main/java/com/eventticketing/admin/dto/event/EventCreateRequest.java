package com.eventticketing.admin.dto.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;

@Builder
public record EventCreateRequest(
        @NotNull(message = "venueId is required") Long venueId,
        @NotBlank(message = "title is required") String title
) {
}
