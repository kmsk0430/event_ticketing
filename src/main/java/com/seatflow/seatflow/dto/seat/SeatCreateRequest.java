package com.seatflow.seatflow.dto.seat;

import jakarta.validation.constraints.NotBlank;
import lombok.Builder;

@Builder
public record SeatCreateRequest(
        @NotBlank(message = "seatNumber is required") String seatNumber
) {
}
