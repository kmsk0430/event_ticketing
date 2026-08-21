package com.eventticketing.core.payment;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record PaymentConfirmRequest(
        @NotBlank(message = "paymentKey is required") String paymentKey,
        @NotBlank(message = "orderId is required") String orderId,
        @NotNull(message = "amount is required")
        @Positive(message = "amount must be positive") Long amount
) {
}
