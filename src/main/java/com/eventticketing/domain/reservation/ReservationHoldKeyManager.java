package com.eventticketing.domain.reservation;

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

    private String holdKey(Long scheduleId, Long scheduleSeatId) {
        return "event-ticketing:schedule:%d:schedule-seat:%d:hold".formatted(scheduleId, scheduleSeatId);
    }
}
