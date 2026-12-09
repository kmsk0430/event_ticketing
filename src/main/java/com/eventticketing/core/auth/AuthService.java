package com.eventticketing.core.auth;

import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.core.member.Member;
import com.eventticketing.core.member.MemberRepository;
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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    /**
     * 세대가 넘어간 뒤 직전 세대 토큰을 받아 주는 시간. 기준점은 세대가 넘어간 시각(rotatedAt)이다.
     * 재발급 응답을 받기 전에 페이지를 다시 불러왔거나 여러 탭이 같은 쿠키로 동시에 요청하면 브라우저는
     * 이미 교체된 토큰을 한 번 더 보낸다. 이 시간이 지난 뒤의 재사용만 탈취로 판정한다.
     * 같은 시간 동안은 세대를 다시 넘기지 않는다(RefreshSession#issue).
     */
    static final Duration REUSE_GRACE = Duration.ofSeconds(10);

    private final MemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final JwtProperties jwtProperties;
    private final TokenRedisRepository tokenRedisRepository;
    private final RefreshSessionRepository refreshSessionRepository;
    private final TransactionTemplate transactionTemplate;

    @Transactional
    public AuthToken login(LoginRequest request) {
        Member member = memberRepository.findByLoginId(request.loginId())
                .filter(found -> found.getStatus() == MemberStatus.ACTIVE)
                .orElseThrow(() -> new AuthException(ErrorCode.LOGIN_FAILED, "Invalid login id or password."));

        if (!passwordEncoder.matches(request.password(), member.getPassword())) {
            throw new AuthException(ErrorCode.LOGIN_FAILED, "Invalid login id or password.");
        }

        String sessionId = UUID.randomUUID().toString();
        // 기기(로그인)마다 한 행. 토큰은 저장하지 않고 세션의 세대(0에서 시작)만 둔다.
        RefreshSession session = refreshSessionRepository.save(RefreshSession.start(
                member.getId(), sessionId, refreshTokenExpiresAt(LocalDateTime.now())));
        JwtToken token = jwtTokenProvider.createToken(
                member.getId(), member.getLoginId(), member.getRole(), member.getPermissions(), member.getTokenVersion(),
                sessionId, request.rememberMe(), session.getGeneration());

        return AuthToken.from(token);
    }

    /**
     * 리프레시 토큰을 검증하고 새 액세스·리프레시 토큰으로 교체한다(회전).
     *
     * <p>판정은 토큰의 세대와 DB 세션 행의 세대를 비교해서 한다. Redis에 두면 Redis가 비워질 때 모든 로그인이 풀린다.
     * 재사용을 감지하면 세션 행을 지워야 하므로 선언적 트랜잭션 대신 TransactionTemplate을 쓴다.
     * 예외를 던지면 삭제까지 롤백되기 때문에, 트랜잭션은 null을 반환하며 커밋하고 예외는 그 뒤에 던진다.
     */
    public AuthToken reissue(TokenReissueRequest request) {
        String refreshToken = request.refreshToken();

        if (!jwtTokenProvider.validateToken(refreshToken) || !jwtTokenProvider.isRefreshToken(refreshToken)) {
            throw invalidRefreshToken();
        }

        Long memberId = jwtTokenProvider.getMemberId(refreshToken);
        String sessionId = jwtTokenProvider.getSessionId(refreshToken);
        // 탈퇴 처리 중(커밋 전)인 회원의 재발급도 막는다. DB의 회원 상태는 커밋 뒤에야 보인다.
        if (tokenRedisRepository.isMemberRevoked(memberId)) {
            throw invalidRefreshToken();
        }

        // 세대 클레임이 없는 토큰은 세대 도입 이전 발급분이다. 대응하는 세션 행도 없다.
        Long tokenGeneration = jwtTokenProvider.getRefreshGeneration(refreshToken);
        if (tokenGeneration == null) {
            throw invalidRefreshToken();
        }

        boolean rememberMe = jwtTokenProvider.isRememberMe(refreshToken);
        JwtToken token = transactionTemplate.execute(
                status -> rotate(memberId, sessionId, tokenGeneration, rememberMe));
        if (token == null) {
            throw invalidRefreshToken();
        }

        return AuthToken.from(token);
    }

    /** 로그아웃한 기기의 세션 행을 지우고, 남은 수명 동안 액세스 토큰을 차단 목록에 올린다. */
    public void logout(MemberPrincipal principal, String accessToken) {
        refreshSessionRepository.deleteByMemberIdAndSessionId(
                principal.memberId(), jwtTokenProvider.getSessionId(accessToken));
        tokenRedisRepository.blacklistAccessToken(accessToken, jwtTokenProvider.getRemainingMilliseconds(accessToken));
    }

    /** 거절이면 null. 재사용 판정에서는 세션 행 삭제를 커밋해야 하므로 예외를 던지지 않는다. */
    private JwtToken rotate(Long memberId, String sessionId, long tokenGeneration, boolean rememberMe) {
        // 같은 세션의 동시 재발급을 행 락으로 줄 세운다. 세대 판정과 갱신이 한 요청씩 이뤄진다.
        RefreshSession session = refreshSessionRepository.findBySessionIdForUpdate(sessionId).orElse(null);
        // 행이 없으면 로그아웃·탈퇴·재사용 폐기된 세션이거나 DB 저장 도입 이전에 발급된 토큰이다.
        if (session == null || !session.getMemberId().equals(memberId)) {
            return null;
        }

        LocalDateTime now = LocalDateTime.now();
        if (session.isReuse(tokenGeneration, now, REUSE_GRACE)) {
            // 서명은 유효한데 이미 교체돼 유예도 지난 세대다. 정상 사용자와 탈취자 중 누가 보냈는지 가릴 수
            // 없으므로 세션을 폐기해 양쪽 모두 재로그인하게 한다.
            refreshSessionRepository.delete(session);
            log.warn("Refresh token reuse detected. Session revoked. memberId={}, sessionId={}, tokenGeneration={}, "
                    + "sessionGeneration={}", memberId, sessionId, tokenGeneration, session.getGeneration());
            return null;
        }

        Member member = memberRepository.findById(memberId)
                .filter(found -> found.getStatus() == MemberStatus.ACTIVE)
                .orElse(null);
        if (member == null) {
            return null;
        }

        long generation = session.issue(tokenGeneration, now, REUSE_GRACE, refreshTokenExpiresAt(now));
        return jwtTokenProvider.createToken(
                member.getId(), member.getLoginId(), member.getRole(), member.getPermissions(), member.getTokenVersion(),
                sessionId, rememberMe, generation);
    }

    private LocalDateTime refreshTokenExpiresAt(LocalDateTime now) {
        return now.plus(jwtProperties.refreshTokenExpiration());
    }

    private AuthException invalidRefreshToken() {
        return new AuthException(ErrorCode.INVALID_REFRESH_TOKEN, "Invalid refresh token.");
    }
}
