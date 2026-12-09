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
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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

    @Mock
    private RefreshSessionRepository refreshSessionRepository;

    // 콜백을 즉시 실행하는 트랜잭션 대역. 커밋·롤백 경계는 RefreshSessionRotationTest가 실제 DB로 검증한다.
    @Mock
    private TransactionTemplate transactionTemplate;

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
                tokenRedisRepository,
                refreshSessionRepository,
                transactionTemplate
        );
        lenient().when(refreshSessionRepository.save(any(RefreshSession.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(transactionTemplate.execute(any())).thenAnswer(invocation ->
                invocation.<TransactionCallback<?>>getArgument(0).doInTransaction(new SimpleTransactionStatus()));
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
        ArgumentCaptor<RefreshSession> saved = ArgumentCaptor.forClass(RefreshSession.class);
        verify(refreshSessionRepository).save(saved.capture());
        assertThat(saved.getValue().getMemberId()).isEqualTo(1L);
        assertThat(saved.getValue().getSessionId()).isEqualTo(jwtTokenProvider.getSessionId(token.refreshToken()));
        assertThat(saved.getValue().getGeneration()).isZero();
        assertThat(jwtTokenProvider.getRefreshGeneration(token.refreshToken())).isZero();
        // 리프레시 세션은 DB에만 둔다.
        verifyNoInteractions(tokenRedisRepository);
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

    @DisplayName("현재 세대의 리프레시 토큰으로 재발급하면 세션을 다음 세대로 넘긴다")
    @Test
    void reissue_success() {
        //given
        Member member = activeMember(1L, "test1", "1111");
        JwtToken issued = jwtTokenProvider.createToken(
                member.getId(), member.getLoginId(), member.getRole(), member.getPermissions(), member.getTokenVersion());
        String sessionId = jwtTokenProvider.getSessionId(issued.refreshToken());
        RefreshSession session = sessionOf(1L, sessionId);
        when(refreshSessionRepository.findBySessionIdForUpdate(sessionId)).thenReturn(Optional.of(session));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));

        //when
        AuthToken reissued = authService.reissue(new TokenReissueRequest(issued.refreshToken()));

        //then
        assertThat(reissued.accessToken()).isNotBlank();
        assertThat(reissued.refreshToken()).isNotEqualTo(issued.refreshToken());
        assertThat(jwtTokenProvider.getMemberId(reissued.accessToken())).isEqualTo(1L);
        assertThat(jwtTokenProvider.getSessionId(reissued.refreshToken())).isEqualTo(sessionId);
        assertThat(session.getGeneration()).isEqualTo(1);
        assertThat(jwtTokenProvider.getRefreshGeneration(reissued.refreshToken())).isEqualTo(1);
        assertThat(session.getRotatedAt()).isNotNull();
        verify(refreshSessionRepository, never()).delete(any(RefreshSession.class));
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

    @DisplayName("두 세대 이상 지난 토큰이면 재사용으로 보고 세션을 폐기한다")
    @Test
    void reissue_reusedRefreshToken_revokesSession() {
        //given
        JwtToken stolen = jwtTokenProvider.createToken(1L, "test1", MemberRole.USER, Set.of(), 0);
        String sessionId = jwtTokenProvider.getSessionId(stolen.refreshToken());
        RefreshSession session = sessionAt(1L, sessionId, 2, LocalDateTime.now());
        when(refreshSessionRepository.findBySessionIdForUpdate(sessionId)).thenReturn(Optional.of(session));

        //when & then
        assertThatThrownBy(() -> authService.reissue(new TokenReissueRequest(stolen.refreshToken())))
                .isInstanceOf(AuthException.class)
                .hasMessage("Invalid refresh token.");
        verify(refreshSessionRepository).delete(session);
        verifyNoInteractions(memberRepository);
    }

    @DisplayName("직전 세대 토큰이라도 유예 시간이 지났으면 세션을 폐기한다")
    @Test
    void reissue_previousGenerationAfterGrace_revokesSession() {
        //given
        JwtToken previous = jwtTokenProvider.createToken(1L, "test1", MemberRole.USER, Set.of(), 0);
        String sessionId = jwtTokenProvider.getSessionId(previous.refreshToken());
        RefreshSession session = sessionAt(
                1L, sessionId, 1, LocalDateTime.now().minus(AuthService.REUSE_GRACE).minusSeconds(1));
        when(refreshSessionRepository.findBySessionIdForUpdate(sessionId)).thenReturn(Optional.of(session));

        //when & then
        assertThatThrownBy(() -> authService.reissue(new TokenReissueRequest(previous.refreshToken())))
                .isInstanceOf(AuthException.class)
                .hasMessage("Invalid refresh token.");
        verify(refreshSessionRepository).delete(session);
    }

    @DisplayName("직전 세대 토큰이 유예 시간 안에 오면 현재 세대로 재발급하고 세대와 기준 시각을 유지한다")
    @Test
    void reissue_previousGenerationWithinGrace_success() {
        //given
        Member member = activeMember(1L, "test1", "1111");
        JwtToken previous = jwtTokenProvider.createToken(1L, "test1", MemberRole.USER, Set.of(), 0);
        String sessionId = jwtTokenProvider.getSessionId(previous.refreshToken());
        LocalDateTime rotatedAt = LocalDateTime.now().minusSeconds(3);
        RefreshSession session = sessionAt(1L, sessionId, 1, rotatedAt);
        when(refreshSessionRepository.findBySessionIdForUpdate(sessionId)).thenReturn(Optional.of(session));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));

        //when
        AuthToken reissued = authService.reissue(new TokenReissueRequest(previous.refreshToken()));

        //then
        assertThat(jwtTokenProvider.getRefreshGeneration(reissued.refreshToken())).isEqualTo(1);
        assertThat(session.getGeneration()).isEqualTo(1);
        assertThat(session.getRotatedAt()).isEqualTo(rotatedAt);
        verify(refreshSessionRepository, never()).delete(any(RefreshSession.class));
    }

    @DisplayName("현재 세대 토큰이 유예 시간 안에 다시 오면 세대를 넘기지 않고 같은 세대로 재발급한다")
    @Test
    void reissue_currentGenerationWithinGrace_doesNotAdvance() {
        //given
        Member member = activeMember(1L, "test1", "1111");
        String sessionId = "session-a";
        JwtToken current = jwtTokenProvider.createToken(1L, "test1", MemberRole.USER, Set.of(), 0, sessionId, false, 1);
        LocalDateTime rotatedAt = LocalDateTime.now().minusSeconds(3);
        RefreshSession session = sessionAt(1L, sessionId, 1, rotatedAt);
        when(refreshSessionRepository.findBySessionIdForUpdate(sessionId)).thenReturn(Optional.of(session));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));

        //when
        AuthToken reissued = authService.reissue(new TokenReissueRequest(current.refreshToken()));

        //then
        assertThat(reissued.refreshToken()).isNotEqualTo(current.refreshToken());
        assertThat(jwtTokenProvider.getRefreshGeneration(reissued.refreshToken())).isEqualTo(1);
        assertThat(session.getGeneration()).isEqualTo(1);
        assertThat(session.getRotatedAt()).isEqualTo(rotatedAt);
    }

    @DisplayName("세션 행이 없으면 재발급에 실패하고 아무것도 지우지 않는다")
    @Test
    void reissue_missingSession_fail() {
        //given
        JwtToken issued = jwtTokenProvider.createToken(1L, "test1", MemberRole.USER, Set.of(), 0);
        when(refreshSessionRepository.findBySessionIdForUpdate(jwtTokenProvider.getSessionId(issued.refreshToken())))
                .thenReturn(Optional.empty());

        //when & then
        assertThatThrownBy(() -> authService.reissue(new TokenReissueRequest(issued.refreshToken())))
                .isInstanceOf(AuthException.class)
                .hasMessage("Invalid refresh token.");
        verify(refreshSessionRepository, never()).delete(any(RefreshSession.class));
    }

    @DisplayName("활성 회원이 아니면 현재 세대 토큰이어도 재발급하지 않고 세대도 넘기지 않는다")
    @Test
    void reissue_inactiveMember_fail() {
        //given
        Member member = activeMember(1L, "test1", "1111");
        member.delete();
        JwtToken issued = jwtTokenProvider.createToken(1L, "test1", MemberRole.USER, Set.of(), 0);
        RefreshSession session = sessionOf(1L, jwtTokenProvider.getSessionId(issued.refreshToken()));
        when(refreshSessionRepository.findBySessionIdForUpdate(jwtTokenProvider.getSessionId(issued.refreshToken())))
                .thenReturn(Optional.of(session));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));

        //when & then
        assertThatThrownBy(() -> authService.reissue(new TokenReissueRequest(issued.refreshToken())))
                .isInstanceOf(AuthException.class)
                .hasMessage("Invalid refresh token.");
        assertThat(session.getGeneration()).isZero();
        assertThat(session.getRotatedAt()).isNull();
    }

    @DisplayName("탈퇴 처리된 회원은 세션을 조회하기 전에 재발급을 거절한다")
    @Test
    void reissue_revokedMember_fail() {
        //given
        JwtToken issued = jwtTokenProvider.createToken(1L, "test1", MemberRole.USER, Set.of(), 0);
        when(tokenRedisRepository.isMemberRevoked(1L)).thenReturn(true);

        //when & then
        assertThatThrownBy(() -> authService.reissue(new TokenReissueRequest(issued.refreshToken())))
                .isInstanceOf(AuthException.class)
                .hasMessage("Invalid refresh token.");
        verifyNoInteractions(refreshSessionRepository);
    }

    @DisplayName("로그아웃하면 해당 기기의 세션 행을 삭제하고 액세스 토큰을 차단한다")
    @Test
    void logout_success() {
        //given
        String accessToken = jwtTokenProvider.createToken(1L, "test1", MemberRole.USER, Set.of(), 0).accessToken();
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());

        //when
        authService.logout(principal, accessToken);

        //then
        verify(refreshSessionRepository).deleteByMemberIdAndSessionId(1L, jwtTokenProvider.getSessionId(accessToken));
        verify(tokenRedisRepository).blacklistAccessToken(eq(accessToken), anyLong());
    }

    private RefreshSession sessionOf(Long memberId, String sessionId) {
        return RefreshSession.start(memberId, sessionId, LocalDateTime.now().plusDays(30));
    }

    /** 세대가 이미 넘어간 세션. rotatedAt은 그 세대로 넘어간 시각이다. */
    private RefreshSession sessionAt(Long memberId, String sessionId, long generation, LocalDateTime rotatedAt) {
        RefreshSession session = sessionOf(memberId, sessionId);
        ReflectionTestUtils.setField(session, "generation", generation);
        ReflectionTestUtils.setField(session, "rotatedAt", rotatedAt);
        return session;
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
