package com.eventticketing.core.auth.dto;

import jakarta.validation.constraints.NotBlank;

public record TokenReissueRequest(
        @NotBlank(message = "refreshToken is required") String refreshToken
) {
}
