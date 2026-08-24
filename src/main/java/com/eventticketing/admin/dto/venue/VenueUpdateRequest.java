package com.eventticketing.admin.dto.venue;

import jakarta.validation.constraints.NotBlank;

public record VenueUpdateRequest(
        @NotBlank(message = "name is required") String name,
        String address
) {
}
