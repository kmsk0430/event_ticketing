package com.eventticketing.user.dto.payment;

import jakarta.validation.constraints.NotNull;

public record PaymentRefundRequest(
        @NotNull(message = "reservationId is required") Long reservationId
) {
}
