package com.eventticketing.core.reservation;

import com.eventticketing.core.event.Event;
import com.eventticketing.core.event.EventRepository;
import com.eventticketing.core.event.EventSchedule;
import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeatStatus;
import com.eventticketing.user.dto.reservation.ReservationHoldRequest;
import com.eventticketing.user.dto.reservation.ReservationResponse;
import com.eventticketing.user.service.ReservationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 만료 처리가 DB를 커밋한 뒤 Redis 삭제 콜백을 실행하기 전에 다른 사용자가 같은 좌석을 선점하는 경합을
 * 결정적으로 재현한다. 콜백 앞에 래치를 걸어 "커밋 완료, 삭제 미실행" 순간을 고정하고 그 사이에 새 선점을 넣는다.
 * DB 커밋과 행 락은 H2에서 실행하고 Redis 경계는 메모리 대역으로 대체한다.
 * 대역은 SETNX와 토큰 비교 삭제의 원자적 계약을 제공하며, Lua 자체의 실행 검증은 수동 검증 기록에 남긴다.
 */
@ActiveProfiles("test")
// 별도 스레드에서 커밋한 데이터도 컨텍스트 종료 시 create-drop으로 정리한다.
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@TestPropertySource(properties = {
        "spring.jpa.show-sql=false",
        "spring.jpa.properties.hibernate.format_sql=false"
})
class ReservationHoldKeyOwnershipConcurrencyTest {

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private ReservationExpireScheduler reservationExpireScheduler;

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private ScheduleSeatRepository scheduleSeatRepository;

    @Autowired
    private EventScheduleRepository eventScheduleRepository;

    @Autowired
    private EventRepository eventRepository;

    @MockitoBean
    private StringRedisTemplate redisTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private String holdKey;

    private final ConcurrentHashMap<String, String> holdKeys = new ConcurrentHashMap<>();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUpRedisFake() {
        holdKeys.clear();
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenAnswer(invocation -> holdKeys.get(invocation.getArgument(0)));
        // TTL 경과는 키가 없는 초기 상태로 표현한다. 실제 시간 경과를 기다리지 않는다.
        when(values.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenAnswer(invocation -> holdKeys.putIfAbsent(
                        invocation.getArgument(0), invocation.getArgument(1)) == null);
        when(redisTemplate.hasKey(anyString()))
                .thenAnswer(invocation -> holdKeys.containsKey(invocation.getArgument(0)));
        // 무조건 DEL로 회귀했을 때도 실제로 키가 없어져 경합 테스트가 실패하도록 한다.
        when(redisTemplate.delete(anyString()))
                .thenAnswer(invocation -> holdKeys.remove(invocation.getArgument(0)) != null);
        when(redisTemplate.execute(any(RedisScript.class), anyList(), anyString()))
                .thenAnswer(invocation -> {
                    List<String> keys = invocation.getArgument(1);
                    String token = invocation.getArgument(2);
                    return holdKeys.remove(keys.get(0), token) ? 1L : 0L;
                });
    }

    @DisplayName("만료 커밋 직후 다른 사용자가 선점하면, 뒤따르는 만료 측 삭제가 새 사용자의 키를 지우지 않는다")
    @Test
    void expireCommitThenNewHold_deleteKeepsNewOwnersKey() throws Exception {
        // given: A의 선점이 만료됐고 Redis 키는 TTL로 이미 사라진 상태
        reservationRepository.deleteAllInBatch();
        Event event = eventRepository.save(Event.create("hold-key-race", 1L));
        LocalDateTime startsAt = LocalDateTime.now().plusDays(1);
        EventSchedule schedule = eventScheduleRepository.save(
                EventSchedule.create(event.getId(), startsAt, startsAt.plusHours(2)));
        ScheduleSeat seat = ScheduleSeat.create(schedule.getId(), "R1", 10000L);
        seat.hold();
        seat = scheduleSeatRepository.save(seat);
        Reservation expiredHoldOfA = Reservation.hold(1L, schedule.getId(), seat.getId(), "token-of-user-a");
        ReflectionTestUtils.setField(expiredHoldOfA, "holdExpiredAt", LocalDateTime.now().minusSeconds(1));
        Long reservationIdOfA = reservationRepository.save(expiredHoldOfA).getId();
        holdKey = ReservationHoldKeyManager.holdKey(schedule.getId(), seat.getId());

        CountDownLatch committed = new CountDownLatch(1);
        CountDownLatch releaseDelete = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            // when: 만료 처리 스레드. 커밋은 끝났지만 Redis 삭제 콜백은 아직 실행되지 않은 순간에 멈춘다.
            Future<?> expire = executor.submit(() ->
                    new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                            @Override
                            public void afterCommit() {
                                committed.countDown();
                                awaitDeleteRelease(releaseDelete);
                            }
                        });
                        reservationExpireScheduler.expireHolds();
                    }));
            assertThat(committed.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(scheduleSeatRepository.findById(seat.getId()).orElseThrow().getStatus())
                    .isEqualTo(ScheduleSeatStatus.AVAILABLE);

            // 그 사이 사용자 B가 같은 좌석을 선점한다. 키가 없으니 SETNX가 성공하고 좌석도 AVAILABLE이다.
            ReservationResponse holdOfB = reservationService.holdWithRedis(
                    2L, new ReservationHoldRequest(schedule.getId(), seat.getId()));
            String tokenOfB = reservationRepository.findById(holdOfB.id()).orElseThrow().getHoldToken();
            assertThat(tokenOfB).isNotBlank();
            assertThat(redisTemplate.opsForValue().get(holdKey)).isEqualTo(tokenOfB);

            // 이제 만료 측 삭제 콜백을 실행시킨다.
            releaseDelete.countDown();
            expire.get(10, TimeUnit.SECONDS);
        } finally {
            releaseDelete.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }

        // then: B의 키는 그대로 남고, DB 상태도 각자 올바르다.
        assertThat(redisTemplate.opsForValue().get(holdKey)).isEqualTo(
                reservationRepository.findAll().stream()
                        .filter(reservation -> reservation.getMemberId() == 2L)
                        .findFirst().orElseThrow().getHoldToken());
        assertThat(reservationRepository.findById(reservationIdOfA).orElseThrow().getStatus())
                .isEqualTo(ReservationStatus.EXPIRED);
        assertThat(scheduleSeatRepository.findById(seat.getId()).orElseThrow().getStatus())
                .isEqualTo(ScheduleSeatStatus.HOLD);
    }

    @DisplayName("대조: 경합이 없으면 만료 측 삭제가 자기 토큰의 키를 지운다")
    @Test
    void expireWithoutRace_deletesOwnKey() {
        reservationRepository.deleteAllInBatch();
        Event event = eventRepository.save(Event.create("hold-key-own", 1L));
        LocalDateTime startsAt = LocalDateTime.now().plusDays(1);
        EventSchedule schedule = eventScheduleRepository.save(
                EventSchedule.create(event.getId(), startsAt, startsAt.plusHours(2)));
        ScheduleSeat seat = ScheduleSeat.create(schedule.getId(), "R2", 10000L);
        seat.hold();
        seat = scheduleSeatRepository.save(seat);
        Reservation expiredHold = Reservation.hold(1L, schedule.getId(), seat.getId(), "token-still-alive");
        ReflectionTestUtils.setField(expiredHold, "holdExpiredAt", LocalDateTime.now().minusSeconds(1));
        reservationRepository.save(expiredHold);
        holdKey = ReservationHoldKeyManager.holdKey(schedule.getId(), seat.getId());
        holdKeys.put(holdKey, "token-still-alive");

        reservationExpireScheduler.expireHolds();

        assertThat(redisTemplate.hasKey(holdKey)).isFalse();
    }

    private static void awaitDeleteRelease(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS))
                    .as("새 선점 확인 후 삭제 콜백을 재개해야 한다")
                    .isTrue();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("삭제 콜백 대기 중 인터럽트", exception);
        }
    }
}
