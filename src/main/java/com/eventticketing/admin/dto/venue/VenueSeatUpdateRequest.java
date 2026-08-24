package com.eventticketing.admin.dto.venue;

import com.eventticketing.core.venue.VenueSeatType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record VenueSeatUpdateRequest(
        @NotBlank(message = "section is required") String section,
        @NotBlank(message = "rowName is required") String rowName,
        @NotBlank(message = "seatNumber is required") String seatNumber,
        @NotNull(message = "x is required") Integer x,
        @NotNull(message = "y is required") Integer y,
        @NotNull(message = "seatType is required") VenueSeatType seatType
) {
}
