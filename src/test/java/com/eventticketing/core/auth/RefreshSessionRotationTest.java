package com.eventticketing.core.auth;

import com.eventticketing.core.auth.dto.AuthToken;
import com.eventticketing.core.auth.dto.LoginRequest;
import com.eventticketing.core.auth.dto.TokenReissueRequest;
import com.eventticketing.core.member.Member;
import com.eventticketing.core.member.MemberRepository;
import com.eventticketing.global.config.security.jwt.JwtToken;
import com.eventticketing.global.config.security.jwt.JwtTokenProvider;
import com.eventticketing.global.config.security.jwt.MemberPrincipal;
import com.eventticketing.global.exception.AuthException;
import com.eventticketing.user.service.MemberService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * 리프레시 세션을 실제 DB(H2)에 저장하고 세대를 넘기고 폐기하는 흐름을 검증한다.
 * 재사용 감지에서 "세션 삭제는 커밋하고 요청은 거절"해야 하므로 테스트 트랜잭션으로 감싸지 않는다.
 * 커밋된 데이터가 다른 테스트에 남지 않도록 클래스 종료 시 컨텍스트를 버린다.
 */
@ActiveProfiles("test")
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RefreshSessionRotationTest {

    @Autowired
    private AuthService authService;

    @Autowired
    private MemberService memberService;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private RefreshSessionRepository refreshSessionRepository;

    @Autowired
    private RefreshSessionCleanupScheduler cleanupScheduler;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @DisplayName("로그인하면 세대 0의 세션 행을 만들고 토큰은 어디에도 저장하지 않는다")
    @Test
    void login_createsSessionRowWithoutStoringToken() {
        Member member = createMember();

        AuthToken token = login(member);

        RefreshSession session = onlySession(member);
        assertThat(session.getSessionId()).isEqualTo(jwtTokenProvider.getSessionId(token.refreshToken()));
        assertThat(session.getGeneration()).isZero();
        assertThat(jwtTokenProvider.getRefreshGeneration(token.refreshToken())).isZero();
        assertThat(session.getRotatedAt()).isNull();
        assertThat(session.getExpiresAt()).isAfter(LocalDateTime.now().plusDays(29));
        // 토큰 원문이나 그 일부(서명)가 어느 컬럼에도 들어가지 않았는지 행 전체를 문자열로 확인한다.
        String row = jdbcTemplate.queryForList("select * from refresh_session where member_id = ?", member.getId())
                .toString();
        assertThat(row).doesNotContain(token.refreshToken());
        assertThat(row).doesNotContain(token.refreshToken().substring(token.refreshToken().lastIndexOf('.') + 1));
    }

    @DisplayName("재발급하면 같은 행의 세대를 올리고 새 토큰은 그 세대를 가진다")
    @Test
    void reissue_advancesGenerationInSameRow() {
        Member member = createMember();
        AuthToken first = login(member);

        // 로그인 직후 같은 초 안에 재발급해도 새 토큰은 이전 토큰과 달라야 한다(jti).
        AuthToken second = reissue(first.refreshToken());

        assertThat(second.refreshToken()).isNotEqualTo(first.refreshToken());
        assertThat(second.accessToken()).isNotEqualTo(first.accessToken());
        RefreshSession session = onlySession(member);
        assertThat(session.getSessionId()).isEqualTo(jwtTokenProvider.getSessionId(first.refreshToken()));
        assertThat(jwtTokenProvider.getSessionId(second.refreshToken())).isEqualTo(session.getSessionId());
        assertThat(session.getGeneration()).isEqualTo(1);
        assertThat(jwtTokenProvider.getRefreshGeneration(second.refreshToken())).isEqualTo(1);
        assertThat(session.getRotatedAt()).isNotNull();
    }

    @DisplayName("여러 탭이 섞어 보내도 유예 시간 안에는 직전 세대와 현재 세대 토큰을 모두 받고 세대를 다시 넘기지 않는다")
    @Test
    void reissue_withinGrace_acceptsPreviousAndCurrentGenerationWithoutAdvancing() {
        Member member = createMember();
        AuthToken t0 = login(member);
        // 탭 1: T0 → T1 (세대 1로 넘어감)
        AuthToken t1 = reissue(t0.refreshToken());
        LocalDateTime rotatedAt = onlySession(member).getRotatedAt();

        // 탭 2: 같은 쿠키 T0으로 동시에 요청. 탭 3: 탭 1의 응답으로 바뀐 쿠키 T1로 요청. 탭 4: 다시 T0.
        AuthToken t2 = reissue(t0.refreshToken());
        AuthToken t3 = reissue(t1.refreshToken());
        AuthToken t4 = reissue(t0.refreshToken());

        RefreshSession session = onlySession(member);
        assertThat(session.getGeneration()).isEqualTo(1);
        assertThat(session.getRotatedAt()).isEqualTo(rotatedAt);
        assertThat(List.of(t1, t2, t3, t4)).allSatisfy(token ->
                assertThat(jwtTokenProvider.getRefreshGeneration(token.refreshToken())).isEqualTo(1));
        // 브라우저 쿠키에 어느 탭의 토큰이 남아도 다음 재발급이 된다.
        assertThat(reissue(t2.refreshToken()).accessToken()).isNotBlank();
        assertThat(reissue(t4.refreshToken()).accessToken()).isNotBlank();
        assertThat(onlySession(member).getGeneration()).isEqualTo(1);
    }

    @DisplayName("유예 시간이 지나면 현재 세대 토큰 어느 것으로든 다음 세대로 넘어간다")
    @Test
    void reissue_currentGenerationAfterGrace_advances() {
        Member member = createMember();
        AuthToken t0 = login(member);
        AuthToken t1 = reissue(t0.refreshToken());
        AuthToken sibling = reissue(t0.refreshToken());
        closeGraceWindow(member);

        AuthToken next = reissue(sibling.refreshToken());

        assertThat(onlySession(member).getGeneration()).isEqualTo(2);
        assertThat(jwtTokenProvider.getRefreshGeneration(next.refreshToken())).isEqualTo(2);
        // 방금 직전 세대가 된 토큰(t1)은 새 유예 시간 안에서는 아직 받는다.
        assertThat(jwtTokenProvider.getRefreshGeneration(reissue(t1.refreshToken()).refreshToken())).isEqualTo(2);
    }

    @DisplayName("유예 시간이 지난 직전 세대 토큰이 다시 쓰이면 세션을 폐기해 최신 토큰까지 막는다")
    @Test
    void reissue_previousGenerationAfterGrace_revokesSession() {
        Member member = createMember();
        AuthToken stolen = login(member);
        AuthToken latest = reissue(stolen.refreshToken());
        closeGraceWindow(member);

        assertInvalid(stolen.refreshToken());

        // 거절 응답과 별개로 세션 삭제는 커밋돼야 한다. 예외로 롤백되면 탈취자가 계속 쓸 수 있다.
        assertThat(sessionsOf(member)).isEmpty();
        assertInvalid(latest.refreshToken());
    }

    @DisplayName("두 세대 이상 지난 토큰은 유예 시간과 무관하게 재사용으로 판정한다")
    @Test
    void reissue_olderThanPreviousGeneration_revokesSession() {
        Member member = createMember();
        AuthToken first = login(member);
        AuthToken second = reissue(first.refreshToken());
        closeGraceWindow(member);
        AuthToken third = reissue(second.refreshToken());
        assertThat(onlySession(member).getGeneration()).isEqualTo(2);

        // 세대 2로 넘어간 직후(유예 안)지만 세대 0 토큰은 직전 세대가 아니다.
        assertInvalid(first.refreshToken());

        assertThat(sessionsOf(member)).isEmpty();
        assertInvalid(third.refreshToken());
    }

    @DisplayName("유예 안에 끼어든 탈취 토큰은 통과하지만 다음 세대로 넘어간 뒤 다시 쓰이면 세션이 폐기된다")
    @Test
    void reissue_forkWithinGrace_isDetectedAfterNextGeneration() {
        Member member = createMember();
        AuthToken t0 = login(member);
        AuthToken victim = reissue(t0.refreshToken());
        // 탈취자가 유예 안에 T0을 써서 현재 세대 토큰을 한 장 얻는다.
        AuthToken attacker = reissue(t0.refreshToken());
        closeGraceWindow(member);
        // 정상 사용자가 먼저 다음 세대로 넘어가고, 그 유예도 지난다.
        AuthToken victimNext = reissue(victim.refreshToken());
        closeGraceWindow(member);

        assertInvalid(attacker.refreshToken());

        assertThat(sessionsOf(member)).isEmpty();
        assertInvalid(victimNext.refreshToken());
    }

    @DisplayName("같은 토큰으로 여러 탭이 동시에 재발급해도 모두 성공하고 세대는 한 번만 넘어간다")
    @Test
    void reissue_concurrentSameToken_allSucceedAndAdvanceOnce() throws Exception {
        Member member = createMember();
        AuthToken first = login(member);
        int tabs = 8;

        ExecutorService executor = Executors.newFixedThreadPool(tabs);
        CountDownLatch ready = new CountDownLatch(tabs);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<AuthToken>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < tabs; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return reissue(first.refreshToken());
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<String> issued = new ArrayList<>();
            for (Future<AuthToken> future : futures) {
                issued.add(future.get(10, TimeUnit.SECONDS).refreshToken());
            }

            assertThat(issued).doesNotHaveDuplicates();
            assertThat(issued).allSatisfy(token ->
                    assertThat(jwtTokenProvider.getRefreshGeneration(token)).isEqualTo(1));
            assertThat(onlySession(member).getGeneration()).isEqualTo(1);
            // 어느 탭이 받은 토큰이든 이어서 쓸 수 있다.
            for (String token : issued) {
                assertThat(reissue(token).accessToken()).isNotBlank();
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @DisplayName("로그아웃은 해당 기기 세션만 지우고 다른 기기의 재발급은 유지한다")
    @Test
    void logout_deletesOnlyCurrentSession() {
        Member member = createMember();
        AuthToken deviceA = login(member);
        AuthToken deviceB = login(member);
        assertThat(sessionsOf(member)).hasSize(2);

        authService.logout(new MemberPrincipal(member.getId(), member.getLoginId(), "", List.of()), deviceA.accessToken());

        assertThat(sessionsOf(member)).extracting(RefreshSession::getSessionId)
                .containsExactly(jwtTokenProvider.getSessionId(deviceB.refreshToken()));
        assertInvalid(deviceA.refreshToken());
        assertThat(reissue(deviceB.refreshToken()).accessToken()).isNotBlank();
    }

    @DisplayName("회원 탈퇴는 모든 기기 세션을 지우고 탈퇴 상태를 저장한다")
    @Test
    void withdraw_deletesEverySession() {
        Member member = createMember();
        AuthToken deviceA = login(member);
        AuthToken deviceB = login(member);

        memberService.delete(member.getId());

        assertThat(sessionsOf(member)).isEmpty();
        assertThat(memberRepository.findById(member.getId()).orElseThrow().getStatus().name()).isEqualTo("DELETED");
        assertInvalid(deviceA.refreshToken());
        assertInvalid(deviceB.refreshToken());
    }

    // 예전에는 Redis의 탈퇴 표시로 막던 구간이다. 지금은 탈퇴가 세션 행을 지우면서 잡은 락이 막는다.
    @DisplayName("탈퇴 트랜잭션이 커밋되기 전에 들어온 재발급은 세션 행 락에서 기다렸다가 거절된다")
    @Test
    void reissue_duringUncommittedWithdrawal_waitsAndIsRejected() throws Exception {
        Member member = createMember();
        AuthToken token = login(member);
        CountDownLatch sessionsDeleted = new CountDownLatch(1);
        CountDownLatch reissueStarted = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> withdrawal = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
                memberService.delete(member.getId());
                sessionsDeleted.countDown();
                // 재발급이 세션 행을 조회하기 시작한 뒤에도 잠시 커밋하지 않는다.
                awaitQuietly(reissueStarted);
                sleepQuietly(300);
            }));
            Future<Throwable> reissued = executor.submit(() -> {
                awaitQuietly(sessionsDeleted);
                reissueStarted.countDown();
                return catchThrowable(() -> reissue(token.refreshToken()));
            });

            withdrawal.get(10, TimeUnit.SECONDS);
            assertThat(reissued.get(10, TimeUnit.SECONDS))
                    .isInstanceOf(AuthException.class)
                    .hasMessage("Invalid refresh token.");
        } finally {
            executor.shutdownNow();
        }
        assertThat(sessionsOf(member)).isEmpty();
        assertThat(memberRepository.findById(member.getId()).orElseThrow().getStatus().name()).isEqualTo("DELETED");
    }

    @DisplayName("세션 행이 없는 토큰은 서명이 유효해도 거절한다")
    @Test
    void reissue_withoutSessionRow_fail() {
        Member member = createMember();
        JwtToken issuedWithoutRow = jwtTokenProvider.createToken(
                member.getId(), member.getLoginId(), member.getRole(), member.getPermissions(), member.getTokenVersion());

        assertInvalid(issuedWithoutRow.refreshToken());
    }

    @DisplayName("다른 회원의 세션 ID를 가진 토큰은 거절하고 그 세션은 유지한다")
    @Test
    void reissue_sessionOfAnotherMember_failAndKeepsSession() {
        Member owner = createMember();
        Member other = createMember();
        AuthToken ownerToken = login(owner);
        JwtToken forged = jwtTokenProvider.createToken(
                other.getId(), other.getLoginId(), other.getRole(), other.getPermissions(), other.getTokenVersion(),
                jwtTokenProvider.getSessionId(ownerToken.refreshToken()), false);

        assertInvalid(forged.refreshToken());

        assertThat(sessionsOf(owner)).hasSize(1);
        assertThat(reissue(ownerToken.refreshToken()).accessToken()).isNotBlank();
    }

    @DisplayName("만료 정리는 만료 시각이 지난 세션만 지운다")
    @Test
    void cleanup_deletesOnlyExpiredSessions() {
        Member member = createMember();
        AuthToken expired = login(member);
        AuthToken alive = login(member);
        jdbcTemplate.update("update refresh_session set expires_at = ? where session_id = ?",
                LocalDateTime.now().minusMinutes(1), jwtTokenProvider.getSessionId(expired.refreshToken()));

        cleanupScheduler.deleteExpiredSessions();

        assertThat(sessionsOf(member)).extracting(RefreshSession::getSessionId)
                .containsExactly(jwtTokenProvider.getSessionId(alive.refreshToken()));
    }

    private void awaitQuietly(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    private Member createMember() {
        String loginId = "rs-" + UUID.randomUUID().toString().substring(0, 12);
        return memberRepository.save(Member.create(loginId, passwordEncoder.encode("1111"), "tester", "01011111111"));
    }

    private AuthToken login(Member member) {
        return authService.login(new LoginRequest(member.getLoginId(), "1111", true));
    }

    private AuthToken reissue(String refreshToken) {
        return authService.reissue(new TokenReissueRequest(refreshToken));
    }

    private void assertInvalid(String refreshToken) {
        assertThatThrownBy(() -> reissue(refreshToken))
                .isInstanceOf(AuthException.class)
                .hasMessage("Invalid refresh token.");
    }

    private List<RefreshSession> sessionsOf(Member member) {
        return refreshSessionRepository.findAll().stream()
                .filter(session -> session.getMemberId().equals(member.getId()))
                .toList();
    }

    private RefreshSession onlySession(Member member) {
        List<RefreshSession> sessions = sessionsOf(member);
        assertThat(sessions).hasSize(1);
        return sessions.get(0);
    }

    /** 마지막 세대 넘김을 유예 시간보다 오래된 일로 만든다(실제로 기다리는 대신 시각을 당긴다). */
    private void closeGraceWindow(Member member) {
        int updated = jdbcTemplate.update(
                "update refresh_session set rotated_at = ? where member_id = ?",
                LocalDateTime.now().minus(AuthService.REUSE_GRACE).minusSeconds(1), member.getId());
        assertThat(updated).isEqualTo(1);
    }
}
