package com.eventticketing.user.service;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;
import com.eventticketing.core.event.*;
import com.eventticketing.core.payment.*;
import com.eventticketing.core.payment.ledger.PaymentLedgerEntryRepository;
import com.eventticketing.core.reservation.*;
import com.eventticketing.core.scheduleseat.*;
import com.eventticketing.user.dto.payment.PaymentReadyRequest;
import com.eventticketing.user.dto.reservation.ReservationHoldRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ActiveProfiles("test")
@SpringBootTest
class MultiSeatReservationTest {
    @Autowired ReservationService service;
    @Autowired ScheduleSeatQueryService seatQuery;
    @Autowired PaymentService payments;
    @Autowired PaymentReservationFinalizer finalizer;
    @Autowired ReservationExpireScheduler expiry;
    @Autowired ReservationRepository reservations;
    @Autowired ScheduleSeatRepository seats;
    @Autowired EventRepository events;
    @Autowired EventScheduleRepository schedules;
    @Autowired PaymentRepository paymentRepository;
    @Autowired PaymentLedgerEntryRepository ledgerEntries;
    @Autowired PlatformTransactionManager transactionManager;
    @MockitoBean StringRedisTemplate redis;
    @MockitoBean ReservationHoldKeyManager keys;
    private ValueOperations<String, String> values;
    private Long scheduleId;
    private Long first;
    private Long second;
    private TransactionTemplate tx;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        tx = new TransactionTemplate(transactionManager);
        values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), anyString(), any(java.time.Duration.class))).thenReturn(true);
        Event event = events.save(Event.create("Multi seat", 1L));
        scheduleId = schedules.save(EventSchedule.create(event.getId(), LocalDateTime.now().plusDays(1),
                LocalDateTime.now().plusDays(1).plusHours(2))).getId();
        first = seats.save(ScheduleSeat.create(scheduleId, "A1", 10000L)).getId();
        second = seats.save(ScheduleSeat.create(scheduleId, "A2", 15000L)).getId();
    }

    // 이 클래스는 트랜잭션 없이 커밋하므로, 같은 H2를 쓰는 다른 테스트가 전체 건수를 세도 영향이 없게 정리한다.
    @AfterEach
    void cleanup() {
        ledgerEntries.deleteAll();
        paymentRepository.deleteAll();
        reservations.deleteAll();
        seats.deleteAll();
        schedules.deleteAll();
        events.deleteAll();
    }

    private Long hold() {
        return service.holdWithRedis(1L, new ReservationHoldRequest(scheduleId, null, List.of(second, first))).id();
    }

    private void assertSeats(ScheduleSeatStatus status) {
        assertThat(seats.findAllById(List.of(first, second))).extracting(ScheduleSeat::getStatus)
                .containsExactly(status, status);
    }

    @Test
    void oneReservationAndPaymentCoverBothSeatsThroughRefund() {
        Long id = hold();
        assertThat(service.getReservation(1L, id).scheduleSeatIds()).containsExactly(first, second);
        assertSeats(ScheduleSeatStatus.HOLD);
        assertThat(reservations.existsByScheduleIdAndScheduleSeatIdAndStatusIn(
                scheduleId, second, List.of(ReservationStatus.HOLD))).isTrue();
        var ready = payments.ready(1L, new PaymentReadyRequest(id));
        assertThat(ready.amount()).isEqualTo(25000L);
        assertThat(payments.ready(1L, new PaymentReadyRequest(id)).paymentId()).isEqualTo(ready.paymentId());
        tx.executeWithoutResult(status -> {
            reservations.findById(id).orElseThrow().paymentPending();
            Payment payment = paymentRepository.findById(ready.paymentId()).orElseThrow();
            payment.confirming("multi-" + id);
            payment.approve("multi-" + id);
        });
        finalizer.finalizeApprovedPayment(ready.paymentId());
        assertSeats(ScheduleSeatStatus.RESERVED);
        tx.executeWithoutResult(status -> paymentRepository.findById(ready.paymentId()).orElseThrow()
                .canceling(PaymentCancellationType.USER_REFUND));
        finalizer.finalizeRefund(ready.paymentId());
        assertSeats(ScheduleSeatStatus.AVAILABLE);
        assertThat(service.getReservation(1L, id).status()).isEqualTo(ReservationStatus.REFUNDED);
    }

    @Test
    void conflictOnSecondSeatRollsBackFirstSeatAndCreatesNoReservation() {
        tx.executeWithoutResult(status -> seats.findById(second).orElseThrow().hold());
        long count = reservations.count();
        assertThatThrownBy(this::hold).isInstanceOf(BusinessException.class);
        assertThat(seats.findById(first).orElseThrow().getStatus()).isEqualTo(ScheduleSeatStatus.AVAILABLE);
        assertThat(reservations.count()).isEqualTo(count);
        verify(keys).deleteIfOwned(eq(scheduleId), eq(first), anyString());
        verify(keys).deleteIfOwned(eq(scheduleId), eq(second), anyString());
    }

    @Test
    void redisConflictReleasesEarlierKeysWithoutTouchingDatabase() {
        when(values.setIfAbsent(eq(ReservationHoldKeyManager.holdKey(scheduleId, second)), anyString(), any(java.time.Duration.class)))
                .thenReturn(false);
        assertThatThrownBy(this::hold).isInstanceOf(BusinessException.class);
        assertSeats(ScheduleSeatStatus.AVAILABLE);
        verify(keys).deleteIfOwned(eq(scheduleId), eq(first), anyString());
        // SETNX가 false로 확정된 좌석은 남의 키라 정리하지 않는다. 먼저 잡은 내 키만 지운다.
        verify(keys, never()).deleteIfOwned(eq(scheduleId), eq(second), anyString());
    }

    @Test
    void cancelAndExpiryReleaseEverySeatAndReadyPayment() {
        Long canceled = hold();
        service.cancel(1L, canceled);
        assertSeats(ScheduleSeatStatus.AVAILABLE);
        Long expired = hold();
        Long paymentId = payments.ready(1L, new PaymentReadyRequest(expired)).paymentId();
        tx.executeWithoutResult(status -> ReflectionTestUtils.setField(reservations.findById(expired).orElseThrow(),
                "holdExpiredAt", LocalDateTime.now().minusMinutes(1)));
        expiry.expireHolds();
        assertSeats(ScheduleSeatStatus.AVAILABLE);
        assertThat(service.getReservation(1L, expired).status()).isEqualTo(ReservationStatus.EXPIRED);
        assertThat(paymentRepository.findById(paymentId).orElseThrow().getStatus()).isEqualTo(PaymentStatus.CANCELED);
        verify(keys, atLeastOnce()).deleteAfterCommit(eq(scheduleId), eq(first), anyString());
        verify(keys, atLeastOnce()).deleteAfterCommit(eq(scheduleId), eq(second), anyString());
    }

    @Test
    void invalidSelectionsAreRejectedBeforeRedis() {
        for (List<Long> ids : List.of(List.<Long>of(), List.of(first, first), List.of(-1L),
                java.util.stream.LongStream.rangeClosed(1, 11).boxed().toList())) {
            assertThatThrownBy(() -> service.holdWithRedis(1L, new ReservationHoldRequest(scheduleId, null, ids)))
                    .isInstanceOf(BusinessException.class);
        }
        verifyNoInteractions(values);
    }

    @Test
    void overlappingBatchesHaveOnlyOneWinnerEvenWithoutRedisProtection() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<Boolean> attempt = () -> {
            start.await();
            try { hold(); return true; } catch (BusinessException conflict) { return false; }
        };
        try {
            Future<Boolean> a = executor.submit(attempt);
            Future<Boolean> b = executor.submit(attempt);
            start.countDown();
            assertThat(List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
            assertSeats(ScheduleSeatStatus.HOLD);
        } finally { executor.shutdownNow(); }
    }

    @Test
    void missingSeatFailsWholeRequestAndRollsBackHeldSeat() {
        long count = reservations.count();
        Long missing = Long.MAX_VALUE;
        assertThatThrownBy(() -> service.holdWithRedis(1L,
                new ReservationHoldRequest(scheduleId, null, List.of(first, missing))))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SCHEDULE_SEAT_NOT_FOUND);
        assertThat(seats.findById(first).orElseThrow().getStatus()).isEqualTo(ScheduleSeatStatus.AVAILABLE);
        assertThat(reservations.count()).isEqualTo(count);
        verify(keys).deleteIfOwned(eq(scheduleId), eq(first), anyString());
        verify(keys).deleteIfOwned(eq(scheduleId), eq(missing), anyString());
    }

    @Test
    void seatFromAnotherScheduleFailsWholeRequestAndRollsBackHeldSeat() {
        Event other = events.save(Event.create("Other", 1L));
        Long otherScheduleId = schedules.save(EventSchedule.create(other.getId(), LocalDateTime.now().plusDays(2),
                LocalDateTime.now().plusDays(2).plusHours(2))).getId();
        Long foreign = seats.save(ScheduleSeat.create(otherScheduleId, "B1", 10000L)).getId();
        long count = reservations.count();

        assertThatThrownBy(() -> service.holdWithRedis(1L,
                new ReservationHoldRequest(scheduleId, null, List.of(first, foreign))))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SCHEDULE_SEAT_MISMATCH);

        assertThat(seats.findAllById(List.of(first, foreign))).extracting(ScheduleSeat::getStatus)
                .containsOnly(ScheduleSeatStatus.AVAILABLE);
        assertThat(reservations.count()).isEqualTo(count);
        verify(keys).deleteIfOwned(eq(scheduleId), eq(first), anyString());
        verify(keys).deleteIfOwned(eq(scheduleId), eq(foreign), anyString());
    }

    @Test
    void readyExtendsHoldForEverySeatOfTheReservation() {
        Long id = hold();
        tx.executeWithoutResult(status -> ReflectionTestUtils.setField(reservations.findById(id).orElseThrow(),
                "holdExpiredAt", LocalDateTime.now().plusMinutes(1)));

        var ready = payments.ready(1L, new PaymentReadyRequest(id));

        // 남은 1분 + 5분 ≈ 6분
        assertThat(ready.holdExpiredAt()).isBetween(LocalDateTime.now().plusMinutes(5).plusSeconds(50), LocalDateTime.now().plusMinutes(6).plusSeconds(5));
        assertThat(reservations.findById(id).orElseThrow().getHoldExpiredAt()).isEqualTo(ready.holdExpiredAt());
        verify(keys).extendIfOwned(eq(scheduleId), eq(first), anyString(), any());
        verify(keys).extendIfOwned(eq(scheduleId), eq(second), anyString(), any());
    }

    @Test
    void myHoldsListsOnlyHoldReservationsOfTheSchedule() {
        Long held = hold();
        Long canceled = service.holdWithRedis(1L, new ReservationHoldRequest(scheduleId, null,
                List.of(seats.save(ScheduleSeat.create(scheduleId, "A3", 12000L)).getId()))).id();
        service.cancel(1L, canceled);

        var holds = service.getMyHolds(1L, scheduleId);

        assertThat(holds).extracting(r -> r.id()).containsExactly(held);
        assertThat(holds.get(0).scheduleSeatIds()).containsExactly(first, second);
        assertThat(holds.get(0).seatLabels()).hasSize(2);
        assertThat(service.getMyHolds(1L, scheduleId + 999)).isEmpty();
        assertThat(service.getMyHolds(2L, scheduleId)).isEmpty();
    }

    @Test
    void startedScheduleIsClosedForSeatsHoldAndReady() {
        Event event = events.save(Event.create("Started", 1L));
        Long startedScheduleId = schedules.save(EventSchedule.create(event.getId(), LocalDateTime.now().minusMinutes(10),
                LocalDateTime.now().plusHours(2))).getId();
        Long seatId = seats.save(ScheduleSeat.create(startedScheduleId, "S1", 10000L)).getId();

        assertThatThrownBy(() -> seatQuery.getSeats(startedScheduleId))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.EVENT_SCHEDULE_CLOSED);
        assertThatThrownBy(() -> service.holdWithRedis(1L, new ReservationHoldRequest(startedScheduleId, null, List.of(seatId))))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.EVENT_SCHEDULE_CLOSED);
        // 회차 검사는 SETNX 뒤 승자 트랜잭션에서 한다. 거절되면 좌석·예약은 그대로이고 자기 토큰의 키만 정리한다.
        assertThat(seats.findById(seatId).orElseThrow().getStatus()).isEqualTo(ScheduleSeatStatus.AVAILABLE);
        assertThat(reservations.count()).isZero();
        verify(keys).deleteIfOwned(eq(startedScheduleId), eq(seatId), anyString());

        // 시작 전에 잡아 둔 선점도 공연이 시작되면 결제 준비가 막힌다.
        Long held = hold();
        tx.executeWithoutResult(status -> ReflectionTestUtils.setField(schedules.findById(scheduleId).orElseThrow(),
                "startsAt", LocalDateTime.now().minusMinutes(1)));
        assertThatThrownBy(() -> payments.ready(1L, new PaymentReadyRequest(held)))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.EVENT_SCHEDULE_CLOSED);
    }

    @Test
    void requestWithBothSeatFieldsIsRejected() {
        assertThatThrownBy(() -> service.holdWithRedis(1L,
                new ReservationHoldRequest(scheduleId, first, List.of(second))))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(values);
    }

    @Test
    void confirmFailureKeepsEverySeatHeldAndCompensationReleasesThemAll() {
        Long id = hold();
        Long paymentId = payments.ready(1L, new PaymentReadyRequest(id)).paymentId();

        // 승인 실패: 예약은 HOLD로 되돌리고 좌석은 그대로 선점 상태를 유지한다.
        tx.executeWithoutResult(status -> {
            reservations.findById(id).orElseThrow().paymentPending();
            paymentRepository.findById(paymentId).orElseThrow().confirming("multi-fail-" + id);
        });
        finalizer.releaseConfirmFailed(paymentId);
        assertThat(service.getReservation(1L, id).status()).isEqualTo(ReservationStatus.HOLD);
        assertSeats(ScheduleSeatStatus.HOLD);

        // 승인 후 확정 실패 보상: 예약을 취소하고 모든 좌석과 키를 풀어 준다.
        Long compensatedId = payments.ready(1L, new PaymentReadyRequest(id)).paymentId();
        tx.executeWithoutResult(status -> {
            reservations.findById(id).orElseThrow().paymentPending();
            Payment payment = paymentRepository.findById(compensatedId).orElseThrow();
            payment.confirming("multi-comp-" + id);
            payment.approve("multi-comp-" + id);
            payment.canceling(PaymentCancellationType.FULFILLMENT_COMPENSATION);
        });
        finalizer.finalizeFulfillmentCompensation(compensatedId);
        assertThat(service.getReservation(1L, id).status()).isEqualTo(ReservationStatus.CANCELED);
        assertSeats(ScheduleSeatStatus.AVAILABLE);
        assertThat(paymentRepository.findById(compensatedId).orElseThrow().getStatus()).isEqualTo(PaymentStatus.CANCELED);
        verify(keys, atLeastOnce()).deleteAfterCommit(eq(scheduleId), eq(first), anyString());
        verify(keys, atLeastOnce()).deleteAfterCommit(eq(scheduleId), eq(second), anyString());
    }
}
