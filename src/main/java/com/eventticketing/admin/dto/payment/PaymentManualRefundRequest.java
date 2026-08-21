package com.eventticketing.admin.dto.payment;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PaymentManualRefundRequest(
        @NotBlank(message = "Manual refund reason is required.")
        @Size(max = 500, message = "Manual refund reason must be 500 characters or less.")
        String reason
) {
}
