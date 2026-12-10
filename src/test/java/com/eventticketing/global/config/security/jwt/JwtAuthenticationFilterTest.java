package com.eventticketing.global.config.security.jwt;

import com.eventticketing.core.auth.RefreshSessionRepository;
import com.eventticketing.core.auth.SessionMember;
import com.eventticketing.core.member.AdminPermission;
import com.eventticketing.core.member.MemberRole;
import com.eventticketing.core.member.MemberStatus;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 액세스 토큰을 받을지는 DB의 세션 행과 회원 상태로 정한다. 실제 DB를 거치는 로그아웃·탈퇴 흐름은
 * AccessTokenSessionCheckTest가 검증하고, 여기서는 조회 결과별 판정만 본다.
 */
class JwtAuthenticationFilterTest {

    private static final String SESSION_ID = "session-1";

    private static final JwtProperties JWT_PROPERTIES = new JwtProperties(
            "event-ticketing-jwt-secret-key-for-test-environment-must-be-long-enough",
            Duration.ofMinutes(30),
            Duration.ofDays(30),
            new JwtProperties.RefreshTokenCookie("refreshToken", "/api/auth", false, "Lax")
    );

    private final JwtTokenProvider jwtTokenProvider = new JwtTokenProvider(JWT_PROPERTIES);
    private final RefreshSessionRepository refreshSessionRepository = mock(RefreshSessionRepository.class);
    private final JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwtTokenProvider, refreshSessionRepository);

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @DisplayName("세션이 살아 있고 회원이 활성 상태면 인증 정보를 설정한다")
    @Test
    void doFilter_liveSession_setsAuthentication() throws ServletException, IOException {
        String accessToken = accessToken("test1", MemberRole.USER, Set.of(), 0);
        sessionMember(MemberStatus.ACTIVE, MemberRole.USER, 0);

        doFilter(accessToken);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication().getName()).isEqualTo("test1");
        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting("authority")
                .containsExactly("ROLE_USER");
        // 토큰에 들어 있는 세션 ID와 회원 ID로 조회한다.
        verify(refreshSessionRepository).findSessionMember(SESSION_ID, 1L);
    }

    @DisplayName("관리자 액세스 토큰이면 관리자 권한을 설정한다")
    @Test
    void doFilter_adminAccessToken_setsAdminAuthority() throws ServletException, IOException {
        Set<AdminPermission> permissions = Set.of(AdminPermission.PAYMENT_RECOVERY_VIEW);
        String accessToken = accessToken("admin", MemberRole.ADMIN, permissions, 0);
        sessionMember(MemberStatus.ACTIVE, MemberRole.ADMIN, 0);

        doFilter(accessToken);

        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting("authority")
                .containsExactlyInAnyOrder("ROLE_ADMIN", "PAYMENT_RECOVERY_VIEW");
    }

    // 로그아웃·탈퇴·리프레시 토큰 재사용 감지는 모두 세션 행을 지운다.
    @DisplayName("세션 행이 없으면 서명과 만료가 유효한 토큰이어도 인증하지 않는다")
    @Test
    void doFilter_missingSession_doesNotSetAuthentication() throws ServletException, IOException {
        String accessToken = accessToken("test1", MemberRole.USER, Set.of(), 0);
        when(refreshSessionRepository.findSessionMember(SESSION_ID, 1L)).thenReturn(Optional.empty());

        doFilter(accessToken);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    // 탈퇴와 동시에 진행된 로그인은 세션 행을 남길 수 있다.
    @DisplayName("탈퇴한 회원이면 세션 행이 남아 있어도 인증하지 않는다")
    @Test
    void doFilter_deletedMemberWithSession_doesNotSetAuthentication() throws ServletException, IOException {
        String accessToken = accessToken("test1", MemberRole.USER, Set.of(), 0);
        sessionMember(MemberStatus.DELETED, MemberRole.USER, 0);

        doFilter(accessToken);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @DisplayName("관리자 토큰이 권한 변경 전 토큰 버전이면 인증하지 않는다")
    @Test
    void doFilter_staleTokenVersion_doesNotSetAuthentication() throws ServletException, IOException {
        String accessToken = accessToken("admin", MemberRole.ADMIN, Set.of(), 0);
        sessionMember(MemberStatus.ACTIVE, MemberRole.ADMIN, 1);

        doFilter(accessToken);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @DisplayName("관리자 토큰의 역할이 회원의 현재 역할과 다르면 인증하지 않는다")
    @Test
    void doFilter_roleChanged_doesNotSetAuthentication() throws ServletException, IOException {
        String accessToken = accessToken("admin", MemberRole.SUPER_ADMIN, Set.of(), 0);
        sessionMember(MemberStatus.ACTIVE, MemberRole.ADMIN, 0);

        doFilter(accessToken);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    // 기존 동작 유지: 일반 사용자 토큰은 역할·버전을 대조하지 않는다. 승격된 회원의 예전 토큰은 일반 사용자 권한으로만 통한다.
    @DisplayName("일반 사용자 토큰은 세션과 회원 상태만 확인한다")
    @Test
    void doFilter_userToken_ignoresRoleAndTokenVersion() throws ServletException, IOException {
        String accessToken = accessToken("test1", MemberRole.USER, Set.of(), 0);
        sessionMember(MemberStatus.ACTIVE, MemberRole.ADMIN, 3);

        doFilter(accessToken);

        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting("authority")
                .containsExactly("ROLE_USER");
    }

    @DisplayName("세션 조회가 실패하면 인증하지 않은 요청으로 넘기고 필터 체인은 계속 진행한다")
    @Test
    void doFilter_sessionLookupFails_continuesUnauthenticated() throws ServletException, IOException {
        String accessToken = accessToken("test1", MemberRole.USER, Set.of(), 0);
        when(refreshSessionRepository.findSessionMember(SESSION_ID, 1L))
                .thenThrow(new DataAccessResourceFailureException("connection refused"));
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request(accessToken), new MockHttpServletResponse(), chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(chain.getRequest()).isNotNull();
    }

    @DisplayName("리프레시 토큰은 액세스 토큰으로 받지 않고 세션도 조회하지 않는다")
    @Test
    void doFilter_refreshToken_doesNotSetAuthentication() throws ServletException, IOException {
        String refreshToken = jwtTokenProvider
                .createToken(1L, "test1", MemberRole.USER, Set.of(), 0, SESSION_ID, false).refreshToken();

        doFilter(refreshToken);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        org.mockito.Mockito.verifyNoInteractions(refreshSessionRepository);
    }

    private String accessToken(String loginId, MemberRole role, Set<AdminPermission> permissions, long tokenVersion) {
        return jwtTokenProvider.createToken(1L, loginId, role, permissions, tokenVersion, SESSION_ID, false).accessToken();
    }

    private void sessionMember(MemberStatus status, MemberRole role, long tokenVersion) {
        when(refreshSessionRepository.findSessionMember(SESSION_ID, 1L))
                .thenReturn(Optional.of(new SessionMember(status, role, tokenVersion)));
    }

    private void doFilter(String token) throws ServletException, IOException {
        filter.doFilter(request(token), new MockHttpServletResponse(), new MockFilterChain());
    }

    private MockHttpServletRequest request(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        return request;
    }
}
