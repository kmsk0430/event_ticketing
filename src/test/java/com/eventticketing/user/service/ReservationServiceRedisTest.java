package com.eventticketing.user.service;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;
import com.eventticketing.core.reservation.ReservationStatus;

import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.core.reservation.ReservationHoldKeyManager;
import com.eventticketing.core.reservation.ReservationRepository;

import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.core.member.MemberRepository;
import com.eventticketing.core.payment.PaymentRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeatStatus;
import com.eventticketing.user.dto.reservation.ReservationHoldRequest;
import com.eventticketing.user.dto.reservation.ReservationResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReservationServiceRedisTest {

    @Mock
    private ReservationRepository reservationRepository;

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private EventScheduleRepository eventScheduleRepository;

    @Mock
    private ScheduleSeatRepository scheduleSeatRepository;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private ReservationDisplayResolver reservationDisplayResolver;

    @Mock
    private ReservationHoldKeyManager reservationHoldKeyManager;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private ReservationService reservationService;

    @BeforeEach
    void setUp() {
        reservationService = new ReservationService(
                reservationRepository,
                scheduleSeatRepository,
                eventScheduleRepository,
                redisTemplate,
                paymentRepository,
                reservationDisplayResolver,
                reservationHoldKeyManager,
                new TransactionTemplate(new NoOpTransactionManager())
        );
        lenient().when(eventScheduleRepository.findBookableStartsAtById(any())).thenReturn(Optional.of(LocalDateTime.now().plusDays(1)));
    }

    @Test
    @DisplayName("비활성 상품 선점은 SETNX 승자의 트랜잭션에서 좌석·예약을 바꾸기 전에 거절하고 자기 키를 정리한다")
    void inactiveProductRejectedAfterSetnxWithoutTouchingSeat() {
        givenRedisHoldAcquired(1L, 1L);
        when(eventScheduleRepository.findBookableStartsAtById(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> reservationService.holdWithRedis(1L, new ReservationHoldRequest(1L, 1L)))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.EVENT_SCHEDULE_NOT_FOUND);

        org.mockito.Mockito.verifyNoInteractions(reservationRepository, scheduleSeatRepository);
        verify(reservationHoldKeyManager).deleteIfOwned(eq(1L), eq(1L), anyString());
    }

    @Test
    @DisplayName("시작 시각이 지난 회차 선점은 좌석·예약을 바꾸기 전에 마감으로 거절하고 자기 키를 정리한다")
    void closedScheduleRejectedAfterSetnxWithoutTouchingSeat() {
        givenRedisHoldAcquired(1L, 1L);
        when(eventScheduleRepository.findBookableStartsAtById(1L))
                .thenReturn(Optional.of(LocalDateTime.now().minusMinutes(1)));

        assertThatThrownBy(() -> reservationService.holdWithRedis(1L, new ReservationHoldRequest(1L, 1L)))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.EVENT_SCHEDULE_CLOSED);

        org.mockito.Mockito.verifyNoInteractions(reservationRepository, scheduleSeatRepository);
        verify(reservationHoldKeyManager).deleteIfOwned(eq(1L), eq(1L), anyString());
    }

    // 콜백을 즉시 실행하는 트랜잭션 스텁. 이 테스트는 트랜잭션 경계가 아니라 Redis-DB 분기를 검증한다.
    private static class NoOpTransactionManager implements PlatformTransactionManager {
        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus status) {
        }

        @Override
        public void rollback(TransactionStatus status) {
        }
    }

    @DisplayName("Redis 방식으로 좌석 선점에 성공한다")
    @Test
    void holdWithRedis_success() {
        //given
        ReservationHoldRequest request = createHoldRequest(1L);
        givenRedisHoldAcquired(1L, 1L);
        when(scheduleSeatRepository.holdIfAvailable(
                1L,
                1L,
                ScheduleSeatStatus.AVAILABLE,
                ScheduleSeatStatus.HOLD
        )).thenReturn(1);
        when(reservationRepository.save(any(Reservation.class)))
                .thenAnswer(invocation -> savedReservation(invocation.getArgument(0), 1L));

        //when
        ReservationResponse response = reservationService.holdWithRedis(1L, request);

        //then
        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.memberId()).isEqualTo(1L);
        assertThat(response.scheduleId()).isEqualTo(1L);
        assertThat(response.scheduleSeatId()).isEqualTo(1L);
        assertThat(response.status()).isEqualTo(ReservationStatus.HOLD);
        assertThat(response.holdExpiredAt()).isNotNull();
    }

    @DisplayName("선점 시 Redis 키 값과 예약의 holdToken에 같은 소유권 토큰을 저장한다")
    @Test
    void holdWithRedis_storesSameOwnerTokenInRedisAndReservation() {
        //given
        ReservationHoldRequest request = createHoldRequest(1L);
        givenRedisHoldAcquired(1L, 1L);
        when(scheduleSeatRepository.holdIfAvailable(1L, 1L, ScheduleSeatStatus.AVAILABLE, ScheduleSeatStatus.HOLD))
                .thenReturn(1);
        ArgumentCaptor<Reservation> saved = ArgumentCaptor.forClass(Reservation.class);
        when(reservationRepository.save(saved.capture()))
                .thenAnswer(invocation -> savedReservation(invocation.getArgument(0), 1L));

        //when
        reservationService.holdWithRedis(1L, request);

        //then
        ArgumentCaptor<String> redisValue = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).setIfAbsent(
                eq("event-ticketing:schedule:1:schedule-seat:1:hold"), redisValue.capture(), eq(Duration.ofMinutes(5)));
        assertThat(saved.getValue().getHoldToken()).isNotBlank().isEqualTo(redisValue.getValue());
    }

    @DisplayName("Redis에 이미 선점 키가 있으면 좌석 선점에 실패한다")
    @Test
    void holdWithRedis_alreadyHeldByRedis_fail() {
        //given
        ReservationHoldRequest request = createHoldRequest(1L);
        String holdKey = "event-ticketing:schedule:1:schedule-seat:1:hold";
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(eq(holdKey), anyString(), eq(Duration.ofMinutes(5)))).thenReturn(false);

        //when then
        assertThatThrownBy(() -> reservationService.holdWithRedis(1L, request))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SCHEDULE_SEAT_NOT_AVAILABLE);

        // SETNX에서 진 요청은 회차 조회를 포함해 DB를 쓰지 않는다(패자가 커넥션 풀을 쓰던 병목의 회귀 방지).
        org.mockito.Mockito.verifyNoInteractions(
                eventScheduleRepository, scheduleSeatRepository, reservationRepository);
        // false는 남의 키가 있다는 확정 응답이라 내 키가 없다. 패자는 정리용 Redis 왕복도 하지 않는다.
        org.mockito.Mockito.verifyNoInteractions(reservationHoldKeyManager);
    }

    @DisplayName("SETNX 응답을 받지 못하면(예외) 키가 생겼을 수 있으므로 자기 토큰으로 정리한다")
    @Test
    void holdWithRedis_setnxResponseLost_cleansUpOwnKey() {
        ReservationHoldRequest request = createHoldRequest(1L);
        String holdKey = "event-ticketing:schedule:1:schedule-seat:1:hold";
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(eq(holdKey), anyString(), eq(Duration.ofMinutes(5))))
                .thenThrow(new IllegalStateException("redis timeout"));

        assertThatThrownBy(() -> reservationService.holdWithRedis(1L, request))
                .isInstanceOf(IllegalStateException.class);

        ArgumentCaptor<String> sentToken = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).setIfAbsent(eq(holdKey), sentToken.capture(), eq(Duration.ofMinutes(5)));
        verify(reservationHoldKeyManager).deleteIfOwned(1L, 1L, sentToken.getValue());
    }

    @DisplayName("SETNX 결과가 null이면 확정 응답이 아니므로 자기 토큰으로 정리하고 선점 실패로 응답한다")
    @Test
    void holdWithRedis_setnxResultUnknown_cleansUpOwnKey() {
        ReservationHoldRequest request = createHoldRequest(1L);
        String holdKey = "event-ticketing:schedule:1:schedule-seat:1:hold";
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(eq(holdKey), anyString(), eq(Duration.ofMinutes(5)))).thenReturn(null);

        assertThatThrownBy(() -> reservationService.holdWithRedis(1L, request))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SCHEDULE_SEAT_NOT_AVAILABLE);

        verify(reservationHoldKeyManager).deleteIfOwned(eq(1L), eq(1L), anyString());
    }

    @DisplayName("조건부 좌석 UPDATE에 실패하면 Redis 선점 키를 삭제한다")
    @Test
    void holdWithRedis_updateFailed_fail() {
        when(scheduleSeatRepository.existsById(1L)).thenReturn(true);
        when(scheduleSeatRepository.existsByIdAndScheduleId(1L, 1L)).thenReturn(true);
        //given
        ReservationHoldRequest request = createHoldRequest(1L);
        givenRedisHoldAcquired(1L, 1L);
        when(scheduleSeatRepository.holdIfAvailable(
                1L,
                1L,
                ScheduleSeatStatus.AVAILABLE,
                ScheduleSeatStatus.HOLD
        )).thenReturn(0);

        //when then
        assertThatThrownBy(() -> reservationService.holdWithRedis(1L, request))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SCHEDULE_SEAT_NOT_AVAILABLE);

        verify(reservationHoldKeyManager).deleteIfOwned(eq(1L), eq(1L), anyString());
        verify(redisTemplate, never()).delete(anyString());
    }

    @DisplayName("만료 스케줄러가 좌석을 복구했으면 Redis 방식으로 다시 선점에 성공한다")
    @Test
    void holdWithRedis_expiredHold_success() {
        //given
        ReservationHoldRequest request = createHoldRequest(1L);
        givenRedisHoldAcquired(1L, 1L);
        when(scheduleSeatRepository.holdIfAvailable(
                1L,
                1L,
                ScheduleSeatStatus.AVAILABLE,
                ScheduleSeatStatus.HOLD
        )).thenReturn(1);
        when(reservationRepository.save(any(Reservation.class)))
                .thenAnswer(invocation -> savedReservation(invocation.getArgument(0), 2L));

        //when
        ReservationResponse response = reservationService.holdWithRedis(1L, request);

        //then
        assertThat(response.status()).isEqualTo(ReservationStatus.HOLD);
    }

    @DisplayName("Redis 방식 결제 완료 예약 확정에 성공한다")
    @Test
    void confirmPaid_success() {
        //given
        Reservation reservation = holdReservation(1L, 1L, 1L);
        reservation.paymentPending();
        ScheduleSeat scheduleSeat = scheduleSeat(1L);
        scheduleSeat.hold();
        when(reservationRepository.findByIdAndMemberIdForUpdate(1L, 1L)).thenReturn(Optional.of(reservation));
        when(scheduleSeatRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(scheduleSeat));

        //when
        ReservationResponse response = reservationService.confirmPaid(1L, 1L);

        //then
        assertThat(response.status()).isEqualTo(ReservationStatus.RESERVED);
        assertThat(scheduleSeat.getStatus()).isEqualTo(ScheduleSeatStatus.RESERVED);
        verify(reservationHoldKeyManager).deleteAfterCommit(1L, 1L, "hold-token");
    }

    @DisplayName("Redis 방식 예약 취소에 성공한다")
    @Test
    void cancel_success() {
        //given
        Reservation reservation = holdReservation(1L, 1L, 1L);
        ScheduleSeat scheduleSeat = scheduleSeat(1L);
        scheduleSeat.hold();
        when(reservationRepository.findByIdAndMemberIdForUpdate(1L, 1L)).thenReturn(Optional.of(reservation));
        when(scheduleSeatRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(scheduleSeat));

        //when
        ReservationResponse response = reservationService.cancel(1L, 1L);

        //then
        assertThat(response.status()).isEqualTo(ReservationStatus.CANCELED);
        assertThat(scheduleSeat.getStatus()).isEqualTo(ScheduleSeatStatus.AVAILABLE);
        verify(reservationHoldKeyManager).deleteAfterCommit(1L, 1L, "hold-token");
        verify(redisTemplate, never()).delete(anyString());
    }

    @DisplayName("선점한 회원이 아니면 결제 완료 예약 확정에 실패한다")
    @Test
    void confirmPaid_notOwner_fail() {
        //given
        Reservation reservation = holdReservation(1L, 1L, 1L);
        when(reservationRepository.findByIdAndMemberIdForUpdate(1L, 2L)).thenReturn(Optional.empty());

        //when then
        assertThatThrownBy(() -> reservationService.confirmPaid(2L, 1L))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.RESERVATION_NOT_FOUND);

        verify(reservationHoldKeyManager, never()).deleteAfterCommit(anyLong(), anyLong(), any());
    }

    private void givenRedisHoldAcquired(Long memberId, Long scheduleSeatId) {
        String holdKey = "event-ticketing:schedule:%d:schedule-seat:%d:hold".formatted(scheduleSeatId, scheduleSeatId);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(eq(holdKey), anyString(), eq(Duration.ofMinutes(5))))
                .thenReturn(true);
    }

    private ReservationHoldRequest createHoldRequest(Long scheduleSeatId) {
        return ReservationHoldRequest.builder()
                .scheduleId(scheduleSeatId)
                .scheduleSeatId(scheduleSeatId)
                .build();
    }

    private Reservation savedReservation(Reservation reservation, Long id) {
        ReflectionTestUtils.setField(reservation, "id", id);
        return reservation;
    }

    private ScheduleSeat scheduleSeat(Long id) {
        ScheduleSeat scheduleSeat = ScheduleSeat.create(1L, "A" + id, 10000L);
        ReflectionTestUtils.setField(scheduleSeat, "id", id);
        return scheduleSeat;
    }

    private Reservation holdReservation(Long id, Long memberId, Long scheduleSeatId) {
        Reservation reservation = Reservation.hold(memberId, 1L, scheduleSeatId, "hold-token");
        ReflectionTestUtils.setField(reservation, "id", id);
        return reservation;
    }
}
