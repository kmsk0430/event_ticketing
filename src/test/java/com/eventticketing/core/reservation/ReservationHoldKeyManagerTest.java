package com.eventticketing.core.reservation;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.h2.jdbcx.JdbcDataSource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class ReservationHoldKeyManagerTest {

    private static final String HOLD_KEY = "event-ticketing:schedule:1:schedule-seat:2:hold";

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
            holdKeyManager.deleteAfterCommit(1L, 2L);
            verify(redisTemplate, never()).delete(HOLD_KEY);
        });

        verify(redisTemplate).delete(HOLD_KEY);
    }

    @DisplayName("트랜잭션이 롤백되면 선점 키를 삭제하지 않는다")
    @Test
    void deleteAfterCommit_rollback_keepsHoldKey() {
        transactionTemplate.executeWithoutResult(status -> {
            holdKeyManager.deleteAfterCommit(1L, 2L);
            status.setRollbackOnly();
        });

        verify(redisTemplate, never()).delete(HOLD_KEY);
    }

    @DisplayName("활성 트랜잭션이 없으면 선점 키를 즉시 삭제한다")
    @Test
    void deleteAfterCommit_noTransaction_deletesImmediately() {
        holdKeyManager.deleteAfterCommit(1L, 2L);

        verify(redisTemplate).delete(HOLD_KEY);
    }

    @DisplayName("커밋 후 Redis 삭제 실패는 완료된 DB 트랜잭션 결과를 실패로 바꾸지 않는다")
    @Test
    void deleteAfterCommit_redisFailure_doesNotPropagate() {
        doThrow(new IllegalStateException("Redis unavailable"))
                .when(redisTemplate).delete(HOLD_KEY);

        assertThatCode(() -> holdKeyManager.deleteAfterCommit(1L, 2L))
                .doesNotThrowAnyException();
    }

    private TransactionTemplate transactionTemplate() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:hold-key-manager;DB_CLOSE_DELAY=-1");
        return new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    }
}
