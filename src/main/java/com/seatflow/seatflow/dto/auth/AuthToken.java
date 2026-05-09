package com.seatflow.seatflow.dto.auth;

import com.seatflow.seatflow.global.config.security.jwt.JwtToken;

public record AuthToken(
        String grantType,
        String accessToken,
        String refreshToken,
        long accessTokenExpiresIn
) {

    public static AuthToken from(JwtToken token) {
        return new AuthToken("Bearer", token.accessToken(), token.refreshToken(), token.accessTokenExpiresIn());
    }

    public TokenResponse toResponse() {
        return new TokenResponse(grantType, accessToken, accessTokenExpiresIn);
    }
}
