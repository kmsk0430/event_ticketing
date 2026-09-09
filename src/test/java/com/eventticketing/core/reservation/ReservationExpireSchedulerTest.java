package com.eventticketing.core.reservation;

import com.eventticketing.core.payment.PaymentRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeatStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReservationExpireSchedulerTest {

    @Mock
    private ReservationRepository reservationRepository;

    @Mock
    private ScheduleSeatRepository scheduleSeatRepository;

    @Mock
    private ReservationHoldKeyManager reservationHoldKeyManager;

    @Mock
    private PaymentRepository paymentRepository;

    @DisplayName("만료 대상 예약을 만료 처리하고 좌석 상태를 되돌린다")
    @Test
    void expireHolds_success() {
        //given
        ReservationExpireScheduler scheduler = new ReservationExpireScheduler(
                reservationRepository,
                scheduleSeatRepository,
                reservationHoldKeyManager,
                paymentRepository
        );
        Reservation reservation = expiredReservation(1L, 10L, 20L);
        ScheduleSeat scheduleSeat = heldSeat(20L, 10L);
        when(reservationRepository.findExpiredHoldsForUpdate(
                eq(ReservationStatus.HOLD),
                any(LocalDateTime.class),
                any(Pageable.class)
        )).thenReturn(List.of(reservation), List.of());
        when(scheduleSeatRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(scheduleSeat));

        //when
        scheduler.expireHolds();

        //then
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.EXPIRED);
        assertThat(scheduleSeat.getStatus()).isEqualTo(ScheduleSeatStatus.AVAILABLE);
        verify(reservationHoldKeyManager).deleteAfterCommit(10L, 20L, "hold-token-1");
    }

    @DisplayName("만료 대상이 없으면 추가 배치 처리를 중단한다")
    @Test
    void expireHolds_emptyBatch_stop() {
        //given
        ReservationExpireScheduler scheduler = new ReservationExpireScheduler(
                reservationRepository,
                scheduleSeatRepository,
                reservationHoldKeyManager,
                paymentRepository
        );
        when(reservationRepository.findExpiredHoldsForUpdate(
                eq(ReservationStatus.HOLD),
                any(LocalDateTime.class),
                any(Pageable.class)
        )).thenReturn(List.of());

        //when
        scheduler.expireHolds();

        //then
        verify(reservationRepository, times(1)).findExpiredHoldsForUpdate(
                eq(ReservationStatus.HOLD),
                any(LocalDateTime.class),
                any(Pageable.class)
        );
    }

    @DisplayName("한 번 실행할 때 최대 열 개 배치까지만 처리한다")
    @Test
    void expireHolds_maxTenBatches() {
        //given
        ReservationExpireScheduler scheduler = new ReservationExpireScheduler(
                reservationRepository,
                scheduleSeatRepository,
                reservationHoldKeyManager,
                paymentRepository
        );
        when(reservationRepository.findExpiredHoldsForUpdate(
                eq(ReservationStatus.HOLD),
                any(LocalDateTime.class),
                any(Pageable.class)
        )).thenReturn(
                List.of(expiredReservation(1L, 10L, 1L)),
                List.of(expiredReservation(2L, 10L, 2L)),
                List.of(expiredReservation(3L, 10L, 3L)),
                List.of(expiredReservation(4L, 10L, 4L)),
                List.of(expiredReservation(5L, 10L, 5L)),
                List.of(expiredReservation(6L, 10L, 6L)),
                List.of(expiredReservation(7L, 10L, 7L)),
                List.of(expiredReservation(8L, 10L, 8L)),
                List.of(expiredReservation(9L, 10L, 9L)),
                List.of(expiredReservation(10L, 10L, 10L)),
                List.of(expiredReservation(11L, 10L, 11L))
        );
        for (long scheduleSeatId = 1L; scheduleSeatId <= 10L; scheduleSeatId++) {
            when(scheduleSeatRepository.findByIdForUpdate(scheduleSeatId)).thenReturn(Optional.of(heldSeat(scheduleSeatId, 10L)));
        }

        //when
        scheduler.expireHolds();

        //then
        verify(reservationRepository, times(10)).findExpiredHoldsForUpdate(
                eq(ReservationStatus.HOLD),
                any(LocalDateTime.class),
                any(Pageable.class)
        );
        verify(reservationHoldKeyManager, times(10)).deleteAfterCommit(anyLong(), anyLong(), anyString());
    }

    @DisplayName("만료 예약 조회 배치 크기는 백 개를 사용한다")
    @Test
    void expireHolds_batchSizeIsOneHundred() {
        //given
        ReservationExpireScheduler scheduler = new ReservationExpireScheduler(
                reservationRepository,
                scheduleSeatRepository,
                reservationHoldKeyManager,
                paymentRepository
        );
        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        when(reservationRepository.findExpiredHoldsForUpdate(
                eq(ReservationStatus.HOLD),
                any(LocalDateTime.class),
                pageableCaptor.capture()
        )).thenReturn(List.of());

        //when
        scheduler.expireHolds();

        //then
        assertThat(pageableCaptor.getValue().getPageSize()).isEqualTo(100);
    }

    private Reservation expiredReservation(Long id, Long scheduleId, Long scheduleSeatId) {
        Reservation reservation = Reservation.hold(1L, scheduleId, scheduleSeatId, "hold-token-" + id);
        ReflectionTestUtils.setField(reservation, "id", id);
        ReflectionTestUtils.setField(reservation, "holdExpiredAt", LocalDateTime.now().minusSeconds(1));
        return reservation;
    }

    private ScheduleSeat heldSeat(Long id, Long scheduleId) {
        ScheduleSeat scheduleSeat = ScheduleSeat.create(scheduleId, "A" + id, 10000L);
        ReflectionTestUtils.setField(scheduleSeat, "id", id);
        scheduleSeat.hold();
        return scheduleSeat;
    }
}
