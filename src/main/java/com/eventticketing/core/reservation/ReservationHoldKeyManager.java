package com.eventticketing.core.reservation;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Slf4j
@Component
@RequiredArgsConstructor
public class ReservationHoldKeyManager {

    private static final String HOLD_KEY_FORMAT = "event-ticketing:schedule:%d:schedule-seat:%d:hold";

    private final StringRedisTemplate redisTemplate;

    public void deleteAfterCommit(Long scheduleId, Long scheduleSeatId) {
        String holdKey = holdKey(scheduleId, scheduleSeatId);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            delete(holdKey);
            return;
        }

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                delete(holdKey);
            }
        });
    }

    private void delete(String holdKey) {
        try {
            redisTemplate.delete(holdKey);
        } catch (RuntimeException exception) {
            log.warn("Failed to delete committed reservation hold key {}.", holdKey, exception);
        }
    }

    /**
     * 선점·확정·취소·만료·환불이 모두 같은 키를 봐야 하므로 키 형식은 이 한 곳에서만 만든다.
     */
    public static String holdKey(Long scheduleId, Long scheduleSeatId) {
        return HOLD_KEY_FORMAT.formatted(scheduleId, scheduleSeatId);
    }
}
