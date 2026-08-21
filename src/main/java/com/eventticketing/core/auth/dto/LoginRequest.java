package com.eventticketing.core.auth.dto;

import jakarta.validation.constraints.NotBlank;

public record LoginRequest(
        @NotBlank(message = "loginId is required") String loginId,
        @NotBlank(message = "password is required") String password,
        boolean rememberMe
) {
    public LoginRequest(String loginId, String password) {
        this(loginId, password, false);
    }
}
