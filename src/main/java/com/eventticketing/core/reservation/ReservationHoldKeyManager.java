package com.eventticketing.core.reservation;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.List;

/**
 * 좌석 선점 키의 형식과 해제를 한 곳에서 담당한다.
 *
 * 키는 좌석당 하나뿐이고 TTL로 먼저 사라질 수 있다. 만료·환불처럼 키가 이미 없는 상태에서 좌석을 풀면
 * 그 직후 다른 사용자가 새 키를 만들 수 있으므로, 키 이름만으로 지우면 남의 키를 지운다.
 * 그래서 선점 시 저장한 소유권 토큰이 Redis 값과 일치할 때만 지운다(GET과 DEL을 Lua로 원자 실행).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReservationHoldKeyManager {

    private static final String HOLD_KEY_FORMAT = "event-ticketing:schedule:%d:schedule-seat:%d:hold";

    private static final RedisScript<Long> DELETE_IF_OWNED = RedisScript.of("""
            if redis.call('get', KEYS[1]) == ARGV[1] then
                return redis.call('del', KEYS[1])
            end
            return 0
            """, Long.class);

    private static final RedisScript<Long> EXPIRE_IF_OWNED = RedisScript.of("""
            if redis.call('get', KEYS[1]) == ARGV[1] then
                return redis.call('pexpire', KEYS[1], ARGV[2])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redisTemplate;

    /**
     * 결제 준비로 DB 만료 시각이 늘어났을 때 선점 키 TTL도 같이 늘린다. 내 토큰이 들어 있는 키만 건드린다.
     * 키가 이미 TTL로 사라졌으면 되살리지 않는다. 좌석의 진짜 상태는 DB(schedule_seat.status)가 정하므로
     * 키가 없어도 조건부 UPDATE가 남의 선점을 막는다.
     */
    public void extendIfOwned(Long scheduleId, Long scheduleSeatId, String holdToken, Duration ttl) {
        String holdKey = holdKey(scheduleId, scheduleSeatId);
        if (holdToken == null || holdToken.isBlank() || ttl == null || ttl.isNegative() || ttl.isZero()) {
            return;
        }
        try {
            Long extended = redisTemplate.execute(EXPIRE_IF_OWNED, List.of(holdKey), holdToken, String.valueOf(ttl.toMillis()));
            if (extended == null || extended == 0L) {
                log.debug("Hold key {} was absent or owned by another hold. TTL not extended.", holdKey);
            }
        } catch (RuntimeException exception) {
            log.warn("Failed to extend reservation hold key {}.", holdKey, exception);
        }
    }

    /**
     * DB 커밋 뒤에 소유권이 확인된 선점 키를 지운다. 활성 트랜잭션이 없으면 즉시 지운다.
     * 토큰이 없으면(비교용 선점, 토큰 도입 이전 예약) 남의 키일 수 있으므로 지우지 않고 TTL에 맡긴다.
     */
    public void deleteAfterCommit(Long scheduleId, Long scheduleSeatId, String holdToken) {
        String holdKey = holdKey(scheduleId, scheduleSeatId);
        if (holdToken == null || holdToken.isBlank()) {
            log.info("Skipped hold key delete without owner token {}. TTL will expire it.", holdKey);
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            deleteIfOwned(holdKey, holdToken);
            return;
        }

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                deleteIfOwned(holdKey, holdToken);
            }
        });
    }

    /**
     * 선점 직후 DB 저장에 실패한 요청이 자기 키를 즉시 되돌릴 때 쓴다. 트랜잭션 밖에서 호출된다.
     */
    public void deleteIfOwned(Long scheduleId, Long scheduleSeatId, String holdToken) {
        deleteIfOwned(holdKey(scheduleId, scheduleSeatId), holdToken);
    }

    private void deleteIfOwned(String holdKey, String holdToken) {
        try {
            Long deleted = redisTemplate.execute(DELETE_IF_OWNED, List.of(holdKey), holdToken);
            if (deleted == null || deleted == 0L) {
                log.debug("Hold key {} was absent or owned by another hold. Left untouched.", holdKey);
            }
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
