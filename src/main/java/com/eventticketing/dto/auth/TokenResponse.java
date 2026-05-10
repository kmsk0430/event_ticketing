package com.eventticketing.dto.auth;

public record TokenResponse(
        String grantType,
        String accessToken,
        long accessTokenExpiresIn
) {
}
