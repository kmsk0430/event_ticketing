package com.seatflow.seatflow.global.config.security.jwt;

public record JwtToken(
        String accessToken,
        String refreshToken,
        long accessTokenExpiresIn
) {
}
