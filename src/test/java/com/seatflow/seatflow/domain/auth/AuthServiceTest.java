package com.seatflow.seatflow.domain.auth;

import com.seatflow.seatflow.domain.member.Member;
import com.seatflow.seatflow.domain.member.MemberRepository;
import com.seatflow.seatflow.domain.member.MemberStatus;
import com.seatflow.seatflow.dto.auth.AuthToken;
import com.seatflow.seatflow.dto.auth.LoginRequest;
import com.seatflow.seatflow.dto.auth.TokenReissueRequest;
import com.seatflow.seatflow.global.config.security.jwt.JwtProperties;
import com.seatflow.seatflow.global.config.security.jwt.JwtToken;
import com.seatflow.seatflow.global.config.security.jwt.JwtTokenProvider;
import com.seatflow.seatflow.global.config.security.jwt.MemberPrincipal;
import com.seatflow.seatflow.global.config.security.jwt.TokenRedisRepository;
import com.seatflow.seatflow.global.exception.AuthException;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final JwtProperties JWT_PROPERTIES = new JwtProperties(
            "seatflow-jwt-secret-key-for-test-environment-must-be-long-enough",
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

    @DisplayName("로그인에 성공하면 access token을 반환하고 refresh token을 Redis에 저장한다.")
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
        assertThat(jwtTokenProvider.isAccessToken(token.accessToken())).isTrue();
        assertThat(jwtTokenProvider.isRefreshToken(token.refreshToken())).isTrue();
        verify(tokenRedisRepository).saveRefreshToken(
                eq(1L),
                eq(token.refreshToken()),
                eq(JWT_PROPERTIES.refreshTokenExpiration().toMillis())
        );
    }

    @DisplayName("비밀번호가 틀리면 로그인에 실패한다.")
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

    @DisplayName("refresh token이 Redis에 저장된 값과 일치하면 토큰을 재발급한다.")
    @Test
    void reissue_success() {
        //given
        Member member = activeMember(1L, "test1", "1111");
        JwtToken issued = jwtTokenProvider.createToken(member.getId(), member.getLoginId());
        when(tokenRedisRepository.matchesRefreshToken(1L, issued.refreshToken())).thenReturn(true);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));

        //when
        AuthToken reissued = authService.reissue(new TokenReissueRequest(issued.refreshToken()));

        //then
        assertThat(reissued.accessToken()).isNotBlank();
        assertThat(reissued.refreshToken()).isNotBlank();
        assertThat(jwtTokenProvider.getMemberId(reissued.accessToken())).isEqualTo(1L);
        verify(tokenRedisRepository).saveRefreshToken(
                eq(1L),
                eq(reissued.refreshToken()),
                eq(JWT_PROPERTIES.refreshTokenExpiration().toMillis())
        );
    }

    @DisplayName("Redis에 저장된 refresh token과 다르면 재발급에 실패한다.")
    @Test
    void reissue_mismatchedRefreshToken_fail() {
        //given
        JwtToken issued = jwtTokenProvider.createToken(1L, "test1");
        when(tokenRedisRepository.matchesRefreshToken(1L, issued.refreshToken())).thenReturn(false);

        //when & then
        assertThatThrownBy(() -> authService.reissue(new TokenReissueRequest(issued.refreshToken())))
                .isInstanceOf(AuthException.class)
                .hasMessage("Invalid refresh token.");
    }

    @DisplayName("로그아웃하면 refresh token을 삭제하고 access token을 blacklist에 등록한다.")
    @Test
    void logout_success() {
        //given
        String accessToken = jwtTokenProvider.createToken(1L, "test1").accessToken();
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());

        //when
        authService.logout(principal, accessToken);

        //then
        verify(tokenRedisRepository).deleteRefreshToken(1L);
        verify(tokenRedisRepository).blacklistAccessToken(eq(accessToken), anyLong());
    }

    private Member activeMember(Long id, String loginId, String rawPassword) {
        Member member = Member.builder()
                .loginId(loginId)
                .password(passwordEncoder.encode(rawPassword))
                .name("tester")
                .phoneNumber("01011111111")
                .status(MemberStatus.ACTIVE)
                .build();
        ReflectionTestUtils.setField(member, "id", id);
        return member;
    }
}
