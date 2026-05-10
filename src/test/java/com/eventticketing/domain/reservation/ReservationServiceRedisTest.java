package com.eventticketing.domain.reservation;

import com.eventticketing.domain.event.EventScheduleRepository;
import com.eventticketing.domain.member.MemberRepository;
import com.eventticketing.domain.seat.SeatRepository;
import com.eventticketing.dto.reservation.ReservationHoldRequest;
import com.eventticketing.dto.reservation.ReservationResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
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
    private SeatRepository seatRepository;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private ReservationService reservationService;

    @BeforeEach
    void setUp() {
        reservationService = new ReservationService(
                reservationRepository,
                memberRepository,
                eventScheduleRepository,
                seatRepository,
                redisTemplate
        );
    }

    @DisplayName("holdWithRedis_success")
    @Test
    void holdWithRedis_success() {
        //given
        ReservationHoldRequest request = createHoldRequest(1L);
        givenRedisHoldAcquired(1L, 1L);
        when(memberRepository.existsById(1L)).thenReturn(true);
        when(eventScheduleRepository.existsById(1L)).thenReturn(true);
        when(seatRepository.existsById(1L)).thenReturn(true);
        when(reservationRepository.existsByScheduleIdAndSeatIdAndStatusIn(
                eq(1L),
                eq(1L),
                eq(List.of(ReservationStatus.HOLD, ReservationStatus.RESERVED))
        )).thenReturn(false);
        when(reservationRepository.save(any(Reservation.class)))
                .thenAnswer(invocation -> savedReservation(invocation.getArgument(0), 1L));

        //when
        ReservationResponse response = reservationService.holdWithRedis(1L, request);

        //then
        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.memberId()).isEqualTo(1L);
        assertThat(response.scheduleId()).isEqualTo(1L);
        assertThat(response.seatId()).isEqualTo(1L);
        assertThat(response.status()).isEqualTo(ReservationStatus.HOLD);
        assertThat(response.holdExpiredAt()).isNotNull();
    }

    @DisplayName("holdWithRedis_alreadyHeldByRedis_fail")
    @Test
    void holdWithRedis_alreadyHeldByRedis_fail() {
        //given
        ReservationHoldRequest request = createHoldRequest(1L);
        String holdKey = "event-ticketing:schedule:1:seat:1:hold";
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(eq(holdKey), eq("1"), eq(Duration.ofMinutes(5)))).thenReturn(false);

        //when then
        assertThatThrownBy(() -> reservationService.holdWithRedis(1L, request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Seat is not available.");
    }

    @DisplayName("holdWithRedis_missingMember_fail")
    @Test
    void holdWithRedis_missingMember_fail() {
        //given
        ReservationHoldRequest request = createHoldRequest(1L);
        givenRedisHoldAcquired(1L, 1L);
        when(memberRepository.existsById(1L)).thenReturn(false);

        //when then
        assertThatThrownBy(() -> reservationService.holdWithRedis(1L, request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Member not found.");

        verify(redisTemplate).delete("event-ticketing:schedule:1:seat:1:hold");
    }

    @DisplayName("holdWithRedis_missingSeat_fail")
    @Test
    void holdWithRedis_missingSeat_fail() {
        //given
        ReservationHoldRequest request = createHoldRequest(1L);
        givenRedisHoldAcquired(1L, 1L);
        when(memberRepository.existsById(1L)).thenReturn(true);
        when(eventScheduleRepository.existsById(1L)).thenReturn(true);
        when(seatRepository.existsById(1L)).thenReturn(false);

        //when then
        assertThatThrownBy(() -> reservationService.holdWithRedis(1L, request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Seat not found.");

        verify(redisTemplate).delete("event-ticketing:schedule:1:seat:1:hold");
    }

    @DisplayName("holdWithRedis_seatNotAvailable_deletesHoldKey")
    @Test
    void holdWithRedis_seatNotAvailable_deletesHoldKey() {
        //given
        ReservationHoldRequest request = createHoldRequest(1L);
        givenRedisHoldAcquired(1L, 1L);
        when(memberRepository.existsById(1L)).thenReturn(true);
        when(eventScheduleRepository.existsById(1L)).thenReturn(true);
        when(seatRepository.existsById(1L)).thenReturn(true);
        when(reservationRepository.existsByScheduleIdAndSeatIdAndStatusIn(
                eq(1L),
                eq(1L),
                eq(List.of(ReservationStatus.HOLD, ReservationStatus.RESERVED))
        )).thenReturn(true);

        //when then
        assertThatThrownBy(() -> reservationService.holdWithRedis(1L, request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Seat is not available.");

        verify(redisTemplate).delete("event-ticketing:schedule:1:seat:1:hold");
    }

    @DisplayName("confirm_success")
    @Test
    void confirm_success() {
        //given
        Reservation reservation = holdReservation(1L, 1L, 1L);
        when(reservationRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(reservation));

        //when
        ReservationResponse response = reservationService.confirm(1L, 1L);

        //then
        assertThat(response.status()).isEqualTo(ReservationStatus.RESERVED);
        verify(redisTemplate).delete("event-ticketing:schedule:1:seat:1:hold");
    }

    @DisplayName("expire_success")
    @Test
    void expire_success() {
        //given
        Reservation reservation = holdReservation(1L, 1L, 1L);
        when(reservationRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(reservation));

        //when
        ReservationResponse response = reservationService.expire(1L, 1L);

        //then
        assertThat(response.status()).isEqualTo(ReservationStatus.EXPIRED);
        verify(redisTemplate).delete("event-ticketing:schedule:1:seat:1:hold");
    }

    @DisplayName("confirm_notOwner_fail")
    @Test
    void confirm_notOwner_fail() {
        //given
        Reservation reservation = holdReservation(1L, 1L, 1L);
        when(reservationRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(reservation));

        //when then
        assertThatThrownBy(() -> reservationService.confirm(2L, 1L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Reservation is not owned by member.");

        verify(redisTemplate, never()).delete("event-ticketing:schedule:1:seat:1:hold");
    }

    @DisplayName("confirm_expiredHold_fail")
    @Test
    void confirm_expiredHold_fail() {
        //given
        Reservation reservation = holdReservation(1L, 1L, 1L);
        ReflectionTestUtils.setField(reservation, "holdExpiredAt", LocalDateTime.now().minusMinutes(1));
        when(reservationRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(reservation));

        //when then
        assertThatThrownBy(() -> reservationService.confirm(1L, 1L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Reservation hold has expired.");

        verify(redisTemplate, never()).delete("event-ticketing:schedule:1:seat:1:hold");
    }

    private void givenRedisHoldAcquired(Long memberId, Long seatId) {
        String holdKey = "event-ticketing:schedule:%d:seat:%d:hold".formatted(seatId, seatId);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(eq(holdKey), eq(String.valueOf(memberId)), eq(Duration.ofMinutes(5))))
                .thenReturn(true);
    }

    private ReservationHoldRequest createHoldRequest(Long seatId) {
        return ReservationHoldRequest.builder()
                .scheduleId(seatId)
                .seatId(seatId)
                .build();
    }

    private Reservation savedReservation(Reservation reservation, Long id) {
        ReflectionTestUtils.setField(reservation, "id", id);
        return reservation;
    }

    private Reservation holdReservation(Long id, Long memberId, Long seatId) {
        Reservation reservation = Reservation.hold(memberId, 1L, seatId);
        ReflectionTestUtils.setField(reservation, "id", id);
        return reservation;
    }
}
