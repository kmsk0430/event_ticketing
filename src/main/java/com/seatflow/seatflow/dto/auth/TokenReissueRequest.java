package com.seatflow.seatflow.dto.auth;

import jakarta.validation.constraints.NotBlank;

public record TokenReissueRequest(
        @NotBlank(message = "refreshToken is required") String refreshToken
) {
}
