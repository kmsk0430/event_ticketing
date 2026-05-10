package com.seatflow.seatflow.controller;

import com.seatflow.seatflow.domain.auth.AuthService;
import com.seatflow.seatflow.dto.auth.AuthToken;
import com.seatflow.seatflow.dto.auth.LoginRequest;
import com.seatflow.seatflow.dto.auth.TokenReissueRequest;
import com.seatflow.seatflow.global.config.security.jwt.JwtAuthenticationFilter;
import com.seatflow.seatflow.global.config.security.jwt.JwtProperties;
import com.seatflow.seatflow.global.config.security.jwt.MemberPrincipal;
import com.seatflow.seatflow.global.exception.AuthException;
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

    @DisplayName("로그인에 성공하면 access token을 응답하고 refresh token 쿠키를 설정한다.")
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

    @DisplayName("로그인 인증에 실패하면 401을 응답한다.")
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
                .andExpect(jsonPath("$.code").value("401"))
                .andExpect(jsonPath("$.message").value("Invalid login id or password."));
    }

    @DisplayName("refresh token 쿠키가 유효하면 토큰을 재발급하고 refresh token 쿠키를 다시 설정한다.")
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

    @DisplayName("refresh token 검증에 실패하면 401을 응답한다.")
    @Test
    void reissue_invalidRefreshToken_fail() throws Exception {
        //given
        when(authService.reissue(any(TokenReissueRequest.class)))
                .thenThrow(new AuthException("Invalid refresh token."));

        //when & then
        mockMvc.perform(post("/auth/reissue")
                        .cookie(new jakarta.servlet.http.Cookie("refreshToken", "invalid-refresh-token")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("401"))
                .andExpect(jsonPath("$.message").value("Invalid refresh token."));
    }

    @DisplayName("로그아웃하면 access token을 서비스에 전달하고 refresh token 쿠키를 만료시킨다.")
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

    @TestConfiguration
    static class JwtTestConfig {

        @Bean
        JwtProperties jwtProperties() {
            return new JwtProperties(
                    "seatflow-jwt-secret-key-for-test-environment-must-be-long-enough",
                    Duration.ofMinutes(30),
                    Duration.ofDays(30),
                    new JwtProperties.RefreshTokenCookie("refreshToken", "/api/auth", false, "Lax")
            );
        }
    }
}
