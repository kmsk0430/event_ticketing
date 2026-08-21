package com.eventticketing.core.auth.dto;

import com.eventticketing.global.config.security.jwt.JwtToken;

public record AuthToken(
        String grantType,
        String accessToken,
        String refreshToken,
        long accessTokenExpiresIn,
        boolean rememberMe
) {

    public AuthToken(String grantType, String accessToken, String refreshToken, long accessTokenExpiresIn) {
        this(grantType, accessToken, refreshToken, accessTokenExpiresIn, true);
    }

    public static AuthToken from(JwtToken token) {
        return new AuthToken(
                "Bearer", token.accessToken(), token.refreshToken(), token.accessTokenExpiresIn(), token.rememberMe());
    }

    public TokenResponse toResponse() {
        return new TokenResponse(grantType, accessToken, accessTokenExpiresIn);
    }
}
