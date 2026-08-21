package com.eventticketing.global.config.security.jwt;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.Collection;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class TokenRedisRepositoryTest {

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    private final ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
    private final SetOperations<String, String> setOperations = mock(SetOperations.class);
    private final TokenRedisRepository repository = new TokenRedisRepository(redisTemplate);

    @BeforeEach
    void setUp() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
    }

    @DisplayName("리프레시 토큰을 회원과 기기 세션별로 저장한다")
    @Test
    void saveRefreshToken_storesSessionScopedToken() {
        repository.saveRefreshToken(1L, "session-a", "refresh-a", 60_000L);

        verify(valueOperations).set("auth:refresh:1:session-a", "refresh-a", Duration.ofMinutes(1));
        verify(setOperations).add("auth:sessions:1", "session-a");
        verify(redisTemplate).expire("auth:sessions:1", Duration.ofMinutes(1));
    }

    @DisplayName("회원 탈퇴 시 모든 기기 세션과 기존 단일 세션 키를 삭제한다")
    @Test
    void revokeMember_deletesEveryRefreshSession() {
        when(setOperations.members("auth:sessions:1")).thenReturn(Set.of("session-a", "session-b"));

        repository.revokeMember(1L, 1_800_000L);

        verify(valueOperations).set("auth:revoked-member:1", "withdrawn", Duration.ofMinutes(30));
        ArgumentCaptor<Collection<String>> keysCaptor = ArgumentCaptor.forClass(Collection.class);
        verify(redisTemplate).delete(keysCaptor.capture());
        assertThat(keysCaptor.getValue()).containsExactlyInAnyOrder(
                "auth:refresh:1:session-a", "auth:refresh:1:session-b");
        verify(redisTemplate).delete("auth:refresh:1");
        verify(redisTemplate).delete("auth:sessions:1");
    }
}
