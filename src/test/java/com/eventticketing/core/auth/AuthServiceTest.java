package com.eventticketing.core.auth;

import com.eventticketing.core.member.Member;
import com.eventticketing.core.member.MemberRepository;
import com.eventticketing.core.member.MemberRole;
import com.eventticketing.core.member.MemberStatus;
import com.eventticketing.core.auth.dto.AuthToken;
import com.eventticketing.core.auth.dto.LoginRequest;
import com.eventticketing.core.auth.dto.TokenReissueRequest;
import com.eventticketing.global.config.security.jwt.JwtProperties;
import com.eventticketing.global.config.security.jwt.JwtToken;
import com.eventticketing.global.config.security.jwt.JwtTokenProvider;
import com.eventticketing.global.config.security.jwt.MemberPrincipal;
import com.eventticketing.global.config.security.jwt.TokenRedisRepository;
import com.eventticketing.global.exception.AuthException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final JwtProperties JWT_PROPERTIES = new JwtProperties(
            "event-ticketing-jwt-secret-key-for-test-environment-must-be-long-enough",
            Duration.ofMinutes(30),
            Duration.ofDays(30),
            new JwtProperties.RefreshTokenCookie("refreshToken", "/api/auth", false, "Lax")
    );

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private TokenRedisRepository tokenRedisRepository;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    private final JwtTokenProvider jwtTokenProvider = new JwtTokenProvider(JWT_PROPERTIES);

    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(
                memberRepository,
                passwordEncoder,
                jwtTokenProvider,
                JWT_PROPERTIES,
                tokenRedisRepository
        );
    }

    @DisplayName("로그인에 성공하면 토큰을 발급한다")
    @Test
    void login_success() {
        //given
        Member member = activeMember(1L, "test1", "1111");
        when(memberRepository.findByLoginId("test1")).thenReturn(Optional.of(member));

        //when
        AuthToken token = authService.login(new LoginRequest("test1", "1111"));

        //then
        assertThat(token.grantType()).isEqualTo("Bearer");
        assertThat(token.accessToken()).isNotBlank();
        assertThat(token.refreshToken()).isNotBlank();
        assertThat(jwtTokenProvider.getMemberId(token.accessToken())).isEqualTo(1L);
        assertThat(jwtTokenProvider.getAuthentication(token.accessToken()).getAuthorities())
                .extracting("authority")
                .containsExactly("ROLE_USER");
        assertThat(jwtTokenProvider.isAccessToken(token.accessToken())).isTrue();
        assertThat(jwtTokenProvider.isRefreshToken(token.refreshToken())).isTrue();
        assertThat(token.rememberMe()).isFalse();
        verify(tokenRedisRepository).saveRefreshToken(
                eq(1L),
                anyString(),
                eq(token.refreshToken()),
                eq(JWT_PROPERTIES.refreshTokenExpiration().toMillis())
        );
    }

    @DisplayName("같은 회원의 로그인마다 독립된 기기 세션을 발급한다")
    @Test
    void login_multipleDevices_issueDifferentSessions() {
        Member member = activeMember(1L, "test1", "1111");
        when(memberRepository.findByLoginId("test1")).thenReturn(Optional.of(member));

        AuthToken first = authService.login(new LoginRequest("test1", "1111", true));
        AuthToken second = authService.login(new LoginRequest("test1", "1111", true));

        assertThat(jwtTokenProvider.getSessionId(first.refreshToken()))
                .isNotEqualTo(jwtTokenProvider.getSessionId(second.refreshToken()));
        assertThat(first.rememberMe()).isTrue();
        assertThat(second.rememberMe()).isTrue();
    }

    @DisplayName("역할 컬럼 추가 전에 생성된 회원은 사용자 역할로 토큰을 발급한다")
    @Test
    void login_legacyMemberWithoutRole_issuesUserToken() {
        //given
        Member member = activeMember(1L, "test1", "1111");
        ReflectionTestUtils.setField(member, "role", null);
        when(memberRepository.findByLoginId("test1")).thenReturn(Optional.of(member));

        //when
        AuthToken token = authService.login(new LoginRequest("test1", "1111"));

        //then
        assertThat(jwtTokenProvider.getAuthentication(token.accessToken()).getAuthorities())
                .extracting("authority")
                .containsExactly("ROLE_USER");
    }

    @DisplayName("비밀번호가 일치하지 않으면 로그인에 실패한다")
    @Test
    void login_invalidPassword_fail() {
        //given
        Member member = activeMember(1L, "test1", "1111");
        when(memberRepository.findByLoginId("test1")).thenReturn(Optional.of(member));

        //when & then
        assertThatThrownBy(() -> authService.login(new LoginRequest("test1", "wrong")))
                .isInstanceOf(AuthException.class)
                .hasMessage("Invalid login id or password.");
    }

    @DisplayName("저장된 리프레시 토큰으로 토큰 재발급에 성공한다")
    @Test
    void reissue_success() {
        //given
        Member member = activeMember(1L, "test1", "1111");
        JwtToken issued = jwtTokenProvider.createToken(
                member.getId(), member.getLoginId(), member.getRole(), member.getPermissions(), member.getTokenVersion());
        String sessionId = jwtTokenProvider.getSessionId(issued.refreshToken());
        when(tokenRedisRepository.matchesRefreshToken(1L, sessionId, issued.refreshToken())).thenReturn(true);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));

        //when
        AuthToken reissued = authService.reissue(new TokenReissueRequest(issued.refreshToken()));

        //then
        assertThat(reissued.accessToken()).isNotBlank();
        assertThat(reissued.refreshToken()).isNotBlank();
        assertThat(jwtTokenProvider.getMemberId(reissued.accessToken())).isEqualTo(1L);
        assertThat(jwtTokenProvider.getSessionId(reissued.refreshToken())).isEqualTo(sessionId);
        verify(tokenRedisRepository).saveRefreshToken(
                eq(1L),
                eq(sessionId),
                eq(reissued.refreshToken()),
                eq(JWT_PROPERTIES.refreshTokenExpiration().toMillis())
        );
    }

    @DisplayName("형식이 깨진 리프레시 토큰이면 인증 실패로 처리한다")
    @Test
    void reissue_malformedRefreshToken_fail() {
        // JWT 파싱 예외가 그대로 올라가면 인증 실패가 서버 오류(500)로 처리된다.
        //when & then
        assertThatThrownBy(() -> authService.reissue(new TokenReissueRequest("not-a-jwt")))
                .isInstanceOf(AuthException.class)
                .hasMessage("Invalid refresh token.");
    }

    @DisplayName("액세스 토큰으로는 재발급할 수 없다")
    @Test
    void reissue_accessTokenAsRefreshToken_fail() {
        //given
        JwtToken issued = jwtTokenProvider.createToken(1L, "test1", MemberRole.USER, Set.of(), 0);

        //when & then
        assertThatThrownBy(() -> authService.reissue(new TokenReissueRequest(issued.accessToken())))
                .isInstanceOf(AuthException.class)
                .hasMessage("Invalid refresh token.");
    }

    @DisplayName("저장된 리프레시 토큰과 다르면 토큰 재발급에 실패한다")
    @Test
    void reissue_mismatchedRefreshToken_fail() {
        //given
        JwtToken issued = jwtTokenProvider.createToken(1L, "test1", MemberRole.USER, Set.of(), 0);
        when(tokenRedisRepository.matchesRefreshToken(
                1L, jwtTokenProvider.getSessionId(issued.refreshToken()), issued.refreshToken())).thenReturn(false);

        //when & then
        assertThatThrownBy(() -> authService.reissue(new TokenReissueRequest(issued.refreshToken())))
                .isInstanceOf(AuthException.class)
                .hasMessage("Invalid refresh token.");
    }

    @DisplayName("로그아웃하면 리프레시 토큰을 삭제하고 액세스 토큰을 차단한다")
    @Test
    void logout_success() {
        //given
        String accessToken = jwtTokenProvider.createToken(1L, "test1", MemberRole.USER, Set.of(), 0).accessToken();
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());

        //when
        authService.logout(principal, accessToken);

        //then
        verify(tokenRedisRepository).deleteRefreshToken(1L, jwtTokenProvider.getSessionId(accessToken));
        verify(tokenRedisRepository).blacklistAccessToken(eq(accessToken), anyLong());
    }

    private Member activeMember(Long id, String loginId, String rawPassword) {
        Member member = Member.builder()
                .loginId(loginId)
                .password(passwordEncoder.encode(rawPassword))
                .name("tester")
                .phoneNumber("01011111111")
                .status(MemberStatus.ACTIVE)
                .role(MemberRole.USER)
                .build();
        ReflectionTestUtils.setField(member, "id", id);
        return member;
    }
}
