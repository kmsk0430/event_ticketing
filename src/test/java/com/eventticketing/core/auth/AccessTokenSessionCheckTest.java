package com.eventticketing.core.auth;

import com.eventticketing.core.auth.dto.AuthToken;
import com.eventticketing.core.auth.dto.LoginRequest;
import com.eventticketing.core.auth.dto.TokenReissueRequest;
import com.eventticketing.core.member.Member;
import com.eventticketing.core.member.MemberRepository;
import com.eventticketing.global.config.security.jwt.JwtTokenProvider;
import com.eventticketing.global.exception.AuthException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 액세스 토큰을 받을지를 DB의 세션 행과 회원 상태로 판정하는 흐름을 실제 필터 체인과 DB(H2)로 검증한다.
 * 로그아웃·탈퇴·재사용 폐기는 커밋된 뒤의 다음 요청에서 확인해야 하므로 테스트 트랜잭션으로 감싸지 않는다.
 * 인증 경로가 Redis를 쓰지 않는다는 것을 Redis 대역에 호출이 한 번도 없었는지로 확인한다.
 */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AccessTokenSessionCheckTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AuthService authService;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private StringRedisTemplate redisTemplate;

    @AfterEach
    void authenticationNeverTouchesRedis() {
        verifyNoInteractions(redisTemplate);
    }

    @DisplayName("로그인으로 받은 액세스 토큰은 보호 API를 통과한다")
    @Test
    void login_accessTokenIsAccepted() throws Exception {
        AuthToken token = login(createMember());

        assertAccepted(token.accessToken());
    }

    @DisplayName("로그아웃하면 그 기기의 액세스 토큰은 만료 전이어도 바로 거절되고 다른 기기는 유지된다")
    @Test
    void logout_rejectsAccessTokenOfThatDeviceOnly() throws Exception {
        Member member = createMember();
        AuthToken deviceA = login(member);
        AuthToken deviceB = login(member);

        mockMvc.perform(post("/auth/logout").header(HttpHeaders.AUTHORIZATION, bearer(deviceA.accessToken())))
                .andExpect(status().isOk());

        assertRejected(deviceA.accessToken());
        assertAccepted(deviceB.accessToken());
    }

    @DisplayName("탈퇴하면 모든 기기의 액세스 토큰이 바로 거절된다")
    @Test
    void withdraw_rejectsAccessTokensOfEveryDevice() throws Exception {
        Member member = createMember();
        AuthToken deviceA = login(member);
        AuthToken deviceB = login(member);

        mockMvc.perform(delete("/members/me").header(HttpHeaders.AUTHORIZATION, bearer(deviceA.accessToken())))
                .andExpect(status().isOk());

        assertRejected(deviceA.accessToken());
        assertRejected(deviceB.accessToken());
    }

    @DisplayName("리프레시 토큰 재사용으로 세션이 폐기되면 그 세션의 액세스 토큰도 바로 거절된다")
    @Test
    void refreshTokenReuse_rejectsAccessTokensOfRevokedSession() throws Exception {
        Member member = createMember();
        AuthToken first = login(member);
        closeGraceWindow(member);
        AuthToken second = reissue(first.refreshToken());
        closeGraceWindow(member);
        assertAccepted(second.accessToken());

        // 이미 교체되고 유예도 지난 세대의 토큰이 다시 쓰였다.
        assertThatThrownBy(() -> reissue(first.refreshToken())).isInstanceOf(AuthException.class);

        assertRejected(first.accessToken());
        assertRejected(second.accessToken());
    }

    @DisplayName("세션 행이 없는 액세스 토큰은 서명이 유효해도 거절된다")
    @Test
    void accessTokenWithoutSessionRow_isRejected() throws Exception {
        Member member = createMember();
        String accessToken = jwtTokenProvider.createToken(
                member.getId(), member.getLoginId(), member.getRole(), member.getPermissions(), member.getTokenVersion())
                .accessToken();

        assertRejected(accessToken);
    }

    @DisplayName("다른 회원의 세션 ID를 넣은 액세스 토큰은 거절된다")
    @Test
    void accessTokenWithSessionOfAnotherMember_isRejected() throws Exception {
        Member owner = createMember();
        Member other = createMember();
        AuthToken ownerToken = login(owner);
        String forged = jwtTokenProvider.createToken(
                other.getId(), other.getLoginId(), other.getRole(), other.getPermissions(), other.getTokenVersion(),
                jwtTokenProvider.getSessionId(ownerToken.accessToken()), false).accessToken();

        assertRejected(forged);
        assertAccepted(ownerToken.accessToken());
    }

    // 탈퇴와 동시에 진행된 로그인은 탈퇴 트랜잭션의 세션 삭제 뒤에 행을 남길 수 있다.
    @DisplayName("탈퇴한 회원은 세션 행이 남아 있어도 액세스 토큰이 거절된다")
    @Test
    void deletedMemberWithLeftoverSession_isRejected() throws Exception {
        Member member = createMember();
        AuthToken token = login(member);
        jdbcTemplate.update("update member set status = 'DELETED' where id = ?", member.getId());

        assertRejected(token.accessToken());
    }

    private void assertAccepted(String accessToken) throws Exception {
        mockMvc.perform(get("/members/me").header(HttpHeaders.AUTHORIZATION, bearer(accessToken)))
                .andExpect(status().isOk());
    }

    private void assertRejected(String accessToken) throws Exception {
        mockMvc.perform(get("/members/me").header(HttpHeaders.AUTHORIZATION, bearer(accessToken)))
                .andExpect(status().isUnauthorized());
    }

    private String bearer(String accessToken) {
        return "Bearer " + accessToken;
    }

    private Member createMember() {
        String loginId = "at-" + UUID.randomUUID().toString().substring(0, 12);
        return memberRepository.save(Member.create(loginId, passwordEncoder.encode("1111"), "tester", "01011111111"));
    }

    private AuthToken login(Member member) {
        return authService.login(new LoginRequest(member.getLoginId(), "1111", true));
    }

    private AuthToken reissue(String refreshToken) {
        return authService.reissue(new TokenReissueRequest(refreshToken));
    }

    /** 마지막 세대 넘김을 유예 시간보다 오래된 일로 만든다(실제로 기다리는 대신 시각을 당긴다). */
    private void closeGraceWindow(Member member) {
        int updated = jdbcTemplate.update(
                "update refresh_session set rotated_at = ? where member_id = ? and rotated_at is not null",
                LocalDateTime.now().minus(AuthService.REUSE_GRACE).minusSeconds(1), member.getId());
        assertThat(updated).isLessThanOrEqualTo(1);
    }
}
