package com.seatflow.seatflow.dto.auth;

public record TokenResponse(
        String grantType,
        String accessToken,
        long accessTokenExpiresIn
) {
}
