package com.eventticketing.dto.payment;

import jakarta.validation.constraints.NotNull;

public record PaymentReadyRequest(
        @NotNull(message = "reservationId is required") Long reservationId
) {
}
