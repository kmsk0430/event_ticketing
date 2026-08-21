package com.eventticketing.global.config.security.jwt;

public record JwtToken(
        String accessToken,
        String refreshToken,
        long accessTokenExpiresIn,
        boolean rememberMe
) {
}
