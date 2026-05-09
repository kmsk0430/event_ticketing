package com.seatflow.seatflow.global.config.security.jwt;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "jwt")
public record JwtProperties(
        String secret,
        Duration accessTokenExpiration,
        Duration refreshTokenExpiration,
        RefreshTokenCookie refreshTokenCookie
) {

    public record RefreshTokenCookie(
            String name,
            String path,
            boolean secure,
            String sameSite
    ) {
    }
}
