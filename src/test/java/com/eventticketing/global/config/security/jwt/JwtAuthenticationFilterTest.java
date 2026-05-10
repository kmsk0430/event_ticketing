package com.eventticketing.global.config.security.jwt;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.IOException;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JwtAuthenticationFilterTest {

    private static final JwtProperties JWT_PROPERTIES = new JwtProperties(
            "event-ticketing-jwt-secret-key-for-test-environment-must-be-long-enough",
            Duration.ofMinutes(30),
            Duration.ofDays(30),
            new JwtProperties.RefreshTokenCookie("refreshToken", "/api/auth", false, "Lax")
    );

    private final JwtTokenProvider jwtTokenProvider = new JwtTokenProvider(JWT_PROPERTIES);
    private final TokenRedisRepository tokenRedisRepository = mock(TokenRedisRepository.class);
    private final JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwtTokenProvider, tokenRedisRepository);

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @DisplayName("doFilter_validAccessToken_setsAuthentication")
    @Test
    void doFilter_validAccessToken_setsAuthentication() throws ServletException, IOException {
        //given
        String accessToken = jwtTokenProvider.createToken(1L, "test1").accessToken();
        when(tokenRedisRepository.isBlacklisted(accessToken)).thenReturn(false);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);

        //when
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        //then
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication().getName()).isEqualTo("test1");
    }

    @DisplayName("doFilter_blacklistedAccessToken_doesNotSetAuthentication")
    @Test
    void doFilter_blacklistedAccessToken_doesNotSetAuthentication() throws ServletException, IOException {
        //given
        String accessToken = jwtTokenProvider.createToken(1L, "test1").accessToken();
        when(tokenRedisRepository.isBlacklisted(accessToken)).thenReturn(true);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);

        //when
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        //then
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }
}
