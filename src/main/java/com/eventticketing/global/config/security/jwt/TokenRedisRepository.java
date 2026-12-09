package com.eventticketing.global.config.security.jwt;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.List;

@Repository
@RequiredArgsConstructor
public class TokenRedisRepository {

    private static final String BLACKLIST_PREFIX = "auth:blacklist:";
    private static final String REVOKED_MEMBER_PREFIX = "auth:revoked-member:";

    private final StringRedisTemplate redisTemplate;

    /**
     * 탈퇴 회원 표시. 이미 발급된 액세스 토큰을 남은 수명 동안 회원 단위로 차단한다.
     * 리프레시 세션은 DB(refresh_session)에 있으며 탈퇴 트랜잭션에서 함께 삭제한다.
     */
    public void revokeMember(Long memberId, long validityMilliseconds) {
        redisTemplate.opsForValue().set(
                revokedMemberKey(memberId), "withdrawn", Duration.ofMillis(validityMilliseconds));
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

    private String revokedMemberKey(Long memberId) {
        return REVOKED_MEMBER_PREFIX + memberId;
    }

    private String blacklistKey(String accessToken) {
        return BLACKLIST_PREFIX + accessToken;
    }
}
