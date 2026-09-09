package com.eventticketing.core.reservation;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.h2.jdbcx.JdbcDataSource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class ReservationHoldKeyManagerTest {

    private static final String HOLD_KEY = "event-ticketing:schedule:1:schedule-seat:2:hold";
    private static final String TOKEN = "owner-token";

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    private final ReservationHoldKeyManager holdKeyManager = new ReservationHoldKeyManager(redisTemplate);
    private final TransactionTemplate transactionTemplate = transactionTemplate();

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @DisplayName("선점 키는 회차와 회차 좌석 ID로 고정 형식을 만든다")
    @Test
    void holdKey_format() {
        assertThat(ReservationHoldKeyManager.holdKey(1L, 2L)).isEqualTo(HOLD_KEY);
    }

    @DisplayName("활성 트랜잭션에서는 커밋 전까지 선점 키를 삭제하지 않는다")
    @Test
    void deleteAfterCommit_activeTransaction_waitsForCommit() {
        transactionTemplate.executeWithoutResult(status -> {
            holdKeyManager.deleteAfterCommit(1L, 2L, TOKEN);
            verifyNoInteractions(redisTemplate);
        });

        verifyOwnedDelete();
    }

    @DisplayName("트랜잭션이 롤백되면 선점 키를 삭제하지 않는다")
    @Test
    void deleteAfterCommit_rollback_keepsHoldKey() {
        transactionTemplate.executeWithoutResult(status -> {
            holdKeyManager.deleteAfterCommit(1L, 2L, TOKEN);
            status.setRollbackOnly();
        });

        verifyNoInteractions(redisTemplate);
    }

    @DisplayName("활성 트랜잭션이 없으면 선점 키를 즉시 삭제한다")
    @Test
    void deleteAfterCommit_noTransaction_deletesImmediately() {
        holdKeyManager.deleteAfterCommit(1L, 2L, TOKEN);

        verifyOwnedDelete();
    }

    @DisplayName("삭제는 키 이름만이 아니라 소유권 토큰을 함께 보내 값이 일치할 때만 지우게 한다")
    @Test
    void deleteAfterCommit_sendsOwnerTokenToScript() {
        holdKeyManager.deleteAfterCommit(1L, 2L, TOKEN);

        verifyOwnedDelete();
        verify(redisTemplate, never()).delete(HOLD_KEY);
    }

    @DisplayName("소유권 토큰이 없는 예약은 남의 키일 수 있으므로 삭제를 건너뛰고 TTL에 맡긴다")
    @Test
    void deleteAfterCommit_withoutToken_skips() {
        holdKeyManager.deleteAfterCommit(1L, 2L, null);
        holdKeyManager.deleteAfterCommit(1L, 2L, " ");

        verifyNoInteractions(redisTemplate);
    }

    @DisplayName("선점 실패 보상 삭제도 소유권 토큰으로 즉시 지운다")
    @Test
    void deleteIfOwned_deletesImmediatelyWithToken() {
        holdKeyManager.deleteIfOwned(1L, 2L, TOKEN);

        verifyOwnedDelete();
    }

    @DisplayName("커밋 후 Redis 삭제 실패는 완료된 DB 트랜잭션 결과를 실패로 바꾸지 않는다")
    @Test
    void deleteAfterCommit_redisFailure_doesNotPropagate() {
        doThrow(new IllegalStateException("Redis unavailable"))
                .when(redisTemplate).execute(any(RedisScript.class), eq(List.of(HOLD_KEY)), eq(TOKEN));

        assertThatCode(() -> holdKeyManager.deleteAfterCommit(1L, 2L, TOKEN))
                .doesNotThrowAnyException();
    }

    @SuppressWarnings("unchecked")
    private void verifyOwnedDelete() {
        verify(redisTemplate).execute(any(RedisScript.class), eq(List.of(HOLD_KEY)), eq(TOKEN));
    }

    private TransactionTemplate transactionTemplate() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:hold-key-manager;DB_CLOSE_DELAY=-1");
        return new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    }
}
