package com.eventticketing.core.auth.dto;

public record TokenResponse(
        String grantType,
        String accessToken,
        long accessTokenExpiresIn
) {
}
