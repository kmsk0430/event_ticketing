package com.eventticketing.admin.dto.scheduleseat;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record SeatPriceUpdateRequest(
        @NotNull(message = "price is required")
        @Positive(message = "price must be positive") Long price
) {
}
