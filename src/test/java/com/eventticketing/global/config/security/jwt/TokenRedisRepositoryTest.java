package com.eventticketing.global.config.security.jwt;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class TokenRedisRepositoryTest {

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    private final ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
    private final TokenRedisRepository repository = new TokenRedisRepository(redisTemplate);

    @BeforeEach
    void setUp() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @DisplayName("회원 탈퇴 시 회원 단위 차단 키만 만든다(리프레시 세션은 DB에서 삭제한다)")
    @Test
    void revokeMember_setsRevokedMarkerOnly() {
        repository.revokeMember(1L, 1_800_000L);

        verify(valueOperations).set("auth:revoked-member:1", "withdrawn", Duration.ofMinutes(30));
        verify(redisTemplate, never()).delete(anyString());
        verify(redisTemplate, never()).opsForSet();
    }

    @DisplayName("로그아웃 토큰 키와 탈퇴 회원 키를 EXISTS 한 번으로 함께 조회한다")
    @Test
    void isBlacklistedOrMemberRevoked_checksBothKeysInOneCall() {
        List<String> keys = List.of("auth:blacklist:token-a", "auth:revoked-member:1");
        when(redisTemplate.countExistingKeys(keys)).thenReturn(0L);

        assertThat(repository.isBlacklistedOrMemberRevoked("token-a", 1L)).isFalse();

        verify(redisTemplate).countExistingKeys(keys);
        verify(redisTemplate, never()).hasKey(anyString());
    }

    @DisplayName("두 키 중 하나라도 있거나 결과를 받지 못하면 차단으로 판정한다")
    @Test
    void isBlacklistedOrMemberRevoked_blocksWhenAnyKeyExistsOrResultMissing() {
        List<String> keys = List.of("auth:blacklist:token-a", "auth:revoked-member:1");

        when(redisTemplate.countExistingKeys(keys)).thenReturn(1L);
        assertThat(repository.isBlacklistedOrMemberRevoked("token-a", 1L)).isTrue();

        when(redisTemplate.countExistingKeys(keys)).thenReturn(2L);
        assertThat(repository.isBlacklistedOrMemberRevoked("token-a", 1L)).isTrue();

        when(redisTemplate.countExistingKeys(keys)).thenReturn(null);
        assertThat(repository.isBlacklistedOrMemberRevoked("token-a", 1L)).isTrue();
    }
}
