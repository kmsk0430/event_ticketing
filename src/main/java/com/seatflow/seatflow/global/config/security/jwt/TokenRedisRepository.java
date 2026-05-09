package com.seatflow.seatflow.global.config.security.jwt;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.Objects;

@Repository
@RequiredArgsConstructor
public class TokenRedisRepository {

    private static final String REFRESH_TOKEN_PREFIX = "auth:refresh:";
    private static final String BLACKLIST_PREFIX = "auth:blacklist:";

    private final StringRedisTemplate redisTemplate;

    public void saveRefreshToken(Long memberId, String refreshToken, long validityMilliseconds) {
        redisTemplate.opsForValue().set(
                refreshTokenKey(memberId),
                refreshToken,
                Duration.ofMillis(validityMilliseconds)
        );
    }

    public boolean matchesRefreshToken(Long memberId, String refreshToken) {
        return Objects.equals(redisTemplate.opsForValue().get(refreshTokenKey(memberId)), refreshToken);
    }

    public void deleteRefreshToken(Long memberId) {
        redisTemplate.delete(refreshTokenKey(memberId));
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

    public boolean isBlacklisted(String accessToken) {
        return redisTemplate.hasKey(blacklistKey(accessToken));
    }

    private String refreshTokenKey(Long memberId) {
        return REFRESH_TOKEN_PREFIX + memberId;
    }

    private String blacklistKey(String accessToken) {
        return BLACKLIST_PREFIX + accessToken;
    }
}
