package com.seatflow.seatflow.dto.reservation;

import jakarta.validation.constraints.NotNull;
import lombok.Builder;

import java.time.LocalDateTime;

@Builder
public record ReservationConfirmRequest(
        @NotNull(message = "startAt is required") LocalDateTime startAt,
        @NotNull(message = "endAt is required") LocalDateTime endAt
) {
}
