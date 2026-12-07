package com.eventticketing.global.config.security.jwt;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Repository
@RequiredArgsConstructor
public class TokenRedisRepository {

    private static final String REFRESH_TOKEN_PREFIX = "auth:refresh:";
    private static final String BLACKLIST_PREFIX = "auth:blacklist:";
    private static final String MEMBER_SESSIONS_PREFIX = "auth:sessions:";
    private static final String REVOKED_MEMBER_PREFIX = "auth:revoked-member:";

    private final StringRedisTemplate redisTemplate;

    public void saveRefreshToken(Long memberId, String sessionId, String refreshToken, long validityMilliseconds) {
        redisTemplate.opsForValue().set(
                refreshTokenKey(memberId, sessionId),
                refreshToken,
                Duration.ofMillis(validityMilliseconds)
        );
        redisTemplate.opsForSet().add(memberSessionsKey(memberId), sessionId);
        redisTemplate.expire(memberSessionsKey(memberId), Duration.ofMillis(validityMilliseconds));
    }

    public boolean matchesRefreshToken(Long memberId, String sessionId, String refreshToken) {
        return Objects.equals(redisTemplate.opsForValue().get(refreshTokenKey(memberId, sessionId)), refreshToken);
    }

    public void deleteRefreshToken(Long memberId, String sessionId) {
        redisTemplate.delete(refreshTokenKey(memberId, sessionId));
        redisTemplate.opsForSet().remove(memberSessionsKey(memberId), sessionId);
    }

    public void revokeMember(Long memberId, long validityMilliseconds) {
        redisTemplate.opsForValue().set(
                revokedMemberKey(memberId), "withdrawn", Duration.ofMillis(validityMilliseconds));

        Set<String> sessionIds = redisTemplate.opsForSet().members(memberSessionsKey(memberId));
        if (sessionIds != null && !sessionIds.isEmpty()) {
            redisTemplate.delete(sessionIds.stream().map(sessionId -> refreshTokenKey(memberId, sessionId)).toList());
        }
        redisTemplate.delete(REFRESH_TOKEN_PREFIX + memberId);
        redisTemplate.delete(memberSessionsKey(memberId));
    }

    public boolean isMemberRevoked(Long memberId) {
        return redisTemplate.hasKey(revokedMemberKey(memberId));
    }

    public void blacklistAccessToken(String accessToken, long remainingMilliseconds) {
        if (remainingMilliseconds <= 0) {
            return;
        }

        redisTemplate.opsForValue().set(
                blacklistKey(accessToken),
                "logout",
                Duration.ofMillis(remainingMilliseconds)
        );
    }

    /**
     * 인증 필터용. 로그아웃된 액세스 토큰인지와 탈퇴 처리된 회원인지를 EXISTS 한 번으로 확인한다.
     * 인증이 필요한 모든 요청이 지나는 경로라 Redis 왕복을 2회에서 1회로 줄인다. 두 경우 모두 결과가
     * "인증하지 않음"으로 같아 어느 키가 있는지는 구분하지 않는다. 결과를 받지 못하면(null) 차단으로 판정한다.
     */
    public boolean isBlacklistedOrMemberRevoked(String accessToken, Long memberId) {
        Long existing = redisTemplate.countExistingKeys(
                List.of(blacklistKey(accessToken), revokedMemberKey(memberId)));
        return existing == null || existing > 0;
    }

    private String refreshTokenKey(Long memberId, String sessionId) {
        return REFRESH_TOKEN_PREFIX + memberId + ":" + sessionId;
    }

    private String memberSessionsKey(Long memberId) {
        return MEMBER_SESSIONS_PREFIX + memberId;
    }

    private String revokedMemberKey(Long memberId) {
        return REVOKED_MEMBER_PREFIX + memberId;
    }

    private String blacklistKey(String accessToken) {
        return BLACKLIST_PREFIX + accessToken;
    }
}
