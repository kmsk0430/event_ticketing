package com.seatflow.seatflow.dto.reservation;

import jakarta.validation.constraints.NotNull;
import lombok.Builder;

@Builder
public record ReservationHoldRequest(
        @NotNull(message = "seatId is required") Long seatId
) {
}
