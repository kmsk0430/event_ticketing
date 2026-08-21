package com.eventticketing.global.config.security.jwt;

import com.eventticketing.domain.member.AdminPermission;
import com.eventticketing.domain.member.Member;
import com.eventticketing.domain.member.MemberRepository;
import com.eventticketing.domain.member.MemberRole;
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
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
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
    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final JwtAuthenticationFilter filter =
            new JwtAuthenticationFilter(jwtTokenProvider, tokenRedisRepository, memberRepository);

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @DisplayName("유효한 액세스 토큰이면 인증 정보를 설정한다")
    @Test
    void doFilter_validAccessToken_setsAuthentication() throws ServletException, IOException {
        //given
        Member member = member(MemberRole.USER, Set.of(), 0);
        String accessToken = jwtTokenProvider
                .createToken(1L, "test1", MemberRole.USER, Set.of(), 0).accessToken();
        when(tokenRedisRepository.isBlacklisted(accessToken)).thenReturn(false);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);

        //when
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        //then
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication().getName()).isEqualTo("test1");
        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting("authority")
                .containsExactly("ROLE_USER");
        verify(memberRepository, never()).findById(1L);
    }

    @DisplayName("관리자 액세스 토큰이면 관리자 권한을 설정한다")
    @Test
    void doFilter_adminAccessToken_setsAdminAuthority() throws ServletException, IOException {
        //given
        Set<AdminPermission> permissions = Set.of(AdminPermission.PAYMENT_RECOVERY_VIEW);
        Member member = member(MemberRole.ADMIN, permissions, 0);
        String accessToken = jwtTokenProvider
                .createToken(1L, "admin", MemberRole.ADMIN, permissions, 0).accessToken();
        when(tokenRedisRepository.isBlacklisted(accessToken)).thenReturn(false);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);

        //when
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        //then
        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting("authority")
                .containsExactlyInAnyOrder("ROLE_ADMIN", "PAYMENT_RECOVERY_VIEW");
    }

    @DisplayName("차단된 액세스 토큰이면 인증 정보를 설정하지 않는다")
    @Test
    void doFilter_blacklistedAccessToken_doesNotSetAuthentication() throws ServletException, IOException {
        //given
        String accessToken = jwtTokenProvider
                .createToken(1L, "test1", MemberRole.USER, Set.of(), 0).accessToken();
        when(tokenRedisRepository.isBlacklisted(accessToken)).thenReturn(true);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);

        //when
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        //then
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @DisplayName("탈퇴 처리된 회원의 모든 액세스 토큰은 인증하지 않는다")
    @Test
    void doFilter_revokedMember_doesNotSetAuthentication() throws ServletException, IOException {
        String accessToken = jwtTokenProvider
                .createToken(1L, "test1", MemberRole.USER, Set.of(), 0).accessToken();
        when(tokenRedisRepository.isMemberRevoked(1L)).thenReturn(true);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(memberRepository, never()).findById(1L);
    }

    @DisplayName("권한 변경 전 토큰 버전이면 인증 정보를 설정하지 않는다")
    @Test
    void doFilter_staleTokenVersion_doesNotSetAuthentication() throws ServletException, IOException {
        String accessToken = jwtTokenProvider
                .createToken(1L, "admin", MemberRole.ADMIN, Set.of(), 0).accessToken();
        when(tokenRedisRepository.isBlacklisted(accessToken)).thenReturn(false);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member(MemberRole.ADMIN, Set.of(), 1)));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    private Member member(MemberRole role, Set<AdminPermission> permissions, long tokenVersion) {
        return Member.builder()
                .loginId("test1")
                .password("encoded")
                .name("tester")
                .phoneNumber("01011111111")
                .status(com.eventticketing.domain.member.MemberStatus.ACTIVE)
                .role(role)
                .permissions(permissions)
                .tokenVersion(tokenVersion)
                .build();
    }
}
