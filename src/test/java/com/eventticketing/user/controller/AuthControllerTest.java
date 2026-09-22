package com.eventticketing.user.controller;

import com.eventticketing.core.auth.AuthService;
import com.eventticketing.core.auth.dto.AuthToken;
import com.eventticketing.core.auth.dto.LoginRequest;
import com.eventticketing.core.auth.dto.TokenReissueRequest;
import com.eventticketing.global.config.security.jwt.JwtAuthenticationFilter;
import com.eventticketing.global.config.security.jwt.JwtProperties;
import com.eventticketing.global.config.security.jwt.MemberPrincipal;
import com.eventticketing.global.exception.AuthException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthController.class)
@AutoConfigureMockMvc(addFilters = false)
class AuthControllerTest {

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Autowired
    private MockMvc mockMvc;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @DisplayName("로그인에 성공한다")
    @Test
    void login_success() throws Exception {
        //given
        AuthToken token = new AuthToken("Bearer", "access-token", "refresh-token", 1000L);
        when(authService.login(any(LoginRequest.class))).thenReturn(token);

        //when then
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "loginId": "test1",
                                  "password": "1111"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.grantType").value("Bearer"))
                .andExpect(jsonPath("$.data.accessToken").value("access-token"))
                .andExpect(jsonPath("$.data.accessTokenExpiresIn").value(1000L))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.containsString("refreshToken=refresh-token")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.containsString("HttpOnly")));

        verify(authService).login(any(LoginRequest.class));
    }

    @DisplayName("로그인 상태 유지를 선택하지 않으면 세션 쿠키를 발급한다")
    @Test
    void login_withoutRememberMe_issuesSessionCookie() throws Exception {
        AuthToken token = new AuthToken("Bearer", "access-token", "refresh-token", 1000L, false);
        when(authService.login(any(LoginRequest.class))).thenReturn(token);

        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"loginId":"test1","password":"1111","rememberMe":false}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE,
                        org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Max-Age="))));
    }

    @DisplayName("잘못된 인증 정보로 로그인에 실패한다")
    @Test
    void login_invalidCredential_fail() throws Exception {
        //given
        when(authService.login(any(LoginRequest.class)))
                .thenThrow(new AuthException("Invalid login id or password."));

        //when & then
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "loginId": "test1",
                                  "password": "wrong"
                                }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.detail").value("Invalid login id or password."));
    }

    @DisplayName("리프레시 토큰으로 토큰 재발급에 성공한다")
    @Test
    void reissue_success() throws Exception {
        //given
        AuthToken token = new AuthToken("Bearer", "new-access-token", "new-refresh-token", 2000L);
        when(authService.reissue(any(TokenReissueRequest.class))).thenReturn(token);

        //when then
        mockMvc.perform(post("/auth/reissue")
                        .cookie(new jakarta.servlet.http.Cookie("refreshToken", "old-refresh-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").value("new-access-token"))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.containsString("refreshToken=new-refresh-token")));

        verify(authService).reissue(eq(new TokenReissueRequest("old-refresh-token")));
    }

    @DisplayName("잘못된 리프레시 토큰이면 토큰 재발급에 실패한다")
    @Test
    void reissue_invalidRefreshToken_fail() throws Exception {
        //given
        when(authService.reissue(any(TokenReissueRequest.class)))
                .thenThrow(new AuthException("Invalid refresh token."));

        //when & then
        mockMvc.perform(post("/auth/reissue")
                        .cookie(new jakarta.servlet.http.Cookie("refreshToken", "invalid-refresh-token")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.detail").value("Invalid refresh token."));
    }

    @DisplayName("리프레시 토큰 쿠키가 없으면 401로 응답한다")
    @Test
    void reissue_missingRefreshTokenCookie_unauthorized() throws Exception {
        // 아직 로그인한 적 없는 브라우저가 부팅 시 재발급을 시도하는 정상 상황이다.
        // 서버 오류(500)로 다루면 안 된다.
        //when & then
        mockMvc.perform(post("/auth/reissue"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"))
                .andExpect(jsonPath("$.detail").value("Invalid refresh token."));

        verify(authService, never()).reissue(any(TokenReissueRequest.class));
    }

    @DisplayName("로그아웃에 성공한다")
    @Test
    void logout_success() throws Exception {
        //given
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(principal, "access-token", principal.getAuthorities());
        SecurityContextHolder.getContext().setAuthentication(authentication);

        //when then
        mockMvc.perform(post("/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer access-token"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.containsString("refreshToken=")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.containsString("Max-Age=0")));

        verify(authService).logout(principal, "access-token");
    }

    @DisplayName("Authorization 헤더가 Bearer 형식이 아니면 로그아웃에 실패한다")
    @Test
    void logout_invalidAuthorizationHeader_fail() throws Exception {
        //given
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(principal, "access-token", principal.getAuthorities());
        SecurityContextHolder.getContext().setAuthentication(authentication);

        //when then
        mockMvc.perform(post("/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "access-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_ACCESS_TOKEN"))
                .andExpect(jsonPath("$.detail").value("Invalid access token."));

        verify(authService, never()).logout(any(), any());
    }

    @DisplayName("Authorization 헤더가 없으면 로그아웃에 실패한다")
    @Test
    void logout_missingAuthorizationHeader_fail() throws Exception {
        //given
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(principal, "access-token", principal.getAuthorities());
        SecurityContextHolder.getContext().setAuthentication(authentication);

        //when then
        mockMvc.perform(post("/auth/logout"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_ACCESS_TOKEN"))
                .andExpect(jsonPath("$.detail").value("Invalid access token."));

        verify(authService, never()).logout(any(), any());
    }

    @TestConfiguration
    static class JwtTestConfig {

        @Bean
        JwtProperties jwtProperties() {
            return new JwtProperties(
                    "event-ticketing-jwt-secret-key-for-test-environment-must-be-long-enough",
                    Duration.ofMinutes(30),
                    Duration.ofDays(30),
                    new JwtProperties.RefreshTokenCookie("refreshToken", "/api/auth", false, "Lax")
            );
        }
    }
}
