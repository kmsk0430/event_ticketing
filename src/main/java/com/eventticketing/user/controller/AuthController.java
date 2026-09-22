package com.eventticketing.user.controller;

import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.core.auth.AuthService;
import com.eventticketing.core.auth.dto.AuthToken;
import com.eventticketing.core.auth.dto.LoginRequest;
import com.eventticketing.core.auth.dto.TokenReissueRequest;
import com.eventticketing.core.auth.dto.TokenResponse;
import com.eventticketing.global.config.security.jwt.JwtProperties;
import com.eventticketing.global.config.security.jwt.MemberPrincipal;
import com.eventticketing.global.exception.AuthException;
import com.eventticketing.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletResponse;

@RestController
@RequiredArgsConstructor
public class AuthController {

    private static final String BEARER_PREFIX = "Bearer ";

    private final AuthService authService;
    private final JwtProperties jwtProperties;

    @PostMapping("/auth/login")
    public ApiResponse<TokenResponse> login(
            @RequestBody @Valid LoginRequest request,
            HttpServletResponse response
    ) {
        AuthToken token = authService.login(request);
        addRefreshTokenCookie(response, token.refreshToken(), token.rememberMe());

        return ApiResponse.ok(token.toResponse());
    }

    @PostMapping("/auth/reissue")
    public ApiResponse<TokenResponse> reissue(
            @CookieValue("${jwt.refresh-token-cookie.name}") String refreshToken,
            HttpServletResponse response
    ) {
        AuthToken token = authService.reissue(new TokenReissueRequest(refreshToken));
        addRefreshTokenCookie(response, token.refreshToken(), token.rememberMe());

        return ApiResponse.ok(token.toResponse());
    }

    @PostMapping("/auth/logout")
    public ApiResponse<Void> logout(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization,
            HttpServletResponse response
    ) {
        authService.logout(principal, resolveBearerToken(authorization));
        expireRefreshTokenCookie(response);
        return ApiResponse.ok();
    }

    private String resolveBearerToken(String authorization) {
        if (authorization == null || !authorization.startsWith(BEARER_PREFIX)
                || authorization.length() == BEARER_PREFIX.length()) {
            throw new AuthException(ErrorCode.INVALID_ACCESS_TOKEN, "Invalid access token.");
        }

        return authorization.substring(BEARER_PREFIX.length());
    }

    private void addRefreshTokenCookie(HttpServletResponse response, String refreshToken, boolean rememberMe) {
        JwtProperties.RefreshTokenCookie cookieProperties = jwtProperties.refreshTokenCookie();

        ResponseCookie.ResponseCookieBuilder cookieBuilder = ResponseCookie.from(cookieProperties.name(), refreshToken)
                .httpOnly(true)
                .secure(cookieProperties.secure())
                .sameSite(cookieProperties.sameSite())
                .path(cookieProperties.path());

        if (rememberMe) {
            cookieBuilder.maxAge(jwtProperties.refreshTokenExpiration());
        }

        response.addHeader(HttpHeaders.SET_COOKIE, cookieBuilder.build().toString());
    }

    private void expireRefreshTokenCookie(HttpServletResponse response) {
        JwtProperties.RefreshTokenCookie cookieProperties = jwtProperties.refreshTokenCookie();

        ResponseCookie cookie = ResponseCookie.from(cookieProperties.name(), "")
                .httpOnly(true)
                .secure(cookieProperties.secure())
                .sameSite(cookieProperties.sameSite())
                .path(cookieProperties.path())
                .maxAge(0)
                .build();

        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
