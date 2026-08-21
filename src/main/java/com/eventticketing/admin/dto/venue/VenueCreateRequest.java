package com.eventticketing.admin.dto.venue;

import jakarta.validation.constraints.NotBlank;
import lombok.Builder;

@Builder
public record VenueCreateRequest(
        @NotBlank(message = "name is required") String name,
        String address
) {
}
