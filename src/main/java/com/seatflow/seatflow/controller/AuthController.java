package com.seatflow.seatflow.controller;

import com.seatflow.seatflow.domain.auth.AuthService;
import com.seatflow.seatflow.dto.auth.AuthToken;
import com.seatflow.seatflow.dto.auth.LoginRequest;
import com.seatflow.seatflow.dto.auth.TokenReissueRequest;
import com.seatflow.seatflow.dto.auth.TokenResponse;
import com.seatflow.seatflow.global.config.security.jwt.JwtProperties;
import com.seatflow.seatflow.global.config.security.jwt.MemberPrincipal;
import com.seatflow.seatflow.global.response.ApiResponse;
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
        addRefreshTokenCookie(response, token.refreshToken());

        return ApiResponse.ok(token.toResponse());
    }

    @PostMapping("/auth/reissue")
    public ApiResponse<TokenResponse> reissue(
            @CookieValue("${jwt.refresh-token-cookie.name}") String refreshToken,
            HttpServletResponse response
    ) {
        AuthToken token = authService.reissue(new TokenReissueRequest(refreshToken));
        addRefreshTokenCookie(response, token.refreshToken());

        return ApiResponse.ok(token.toResponse());
    }

    @PostMapping("/auth/logout")
    public ApiResponse<Void> logout(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization,
            HttpServletResponse response
    ) {
        authService.logout(principal, authorization.substring(BEARER_PREFIX.length()));
        expireRefreshTokenCookie(response);
        return ApiResponse.ok();
    }

    private void addRefreshTokenCookie(HttpServletResponse response, String refreshToken) {
        JwtProperties.RefreshTokenCookie cookieProperties = jwtProperties.refreshTokenCookie();

        ResponseCookie cookie = ResponseCookie.from(cookieProperties.name(), refreshToken)
                .httpOnly(true)
                .secure(cookieProperties.secure())
                .sameSite(cookieProperties.sameSite())
                .path(cookieProperties.path())
                .maxAge(jwtProperties.refreshTokenExpiration())
                .build();

        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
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
