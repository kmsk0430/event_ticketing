package com.eventticketing.domain.reservation;

import com.eventticketing.domain.event.EventSchedule;
import com.eventticketing.domain.event.EventScheduleRepository;
import com.eventticketing.domain.member.Member;
import com.eventticketing.domain.member.MemberRepository;
import com.eventticketing.domain.seat.Seat;
import com.eventticketing.domain.seat.SeatRepository;
import com.eventticketing.dto.reservation.ReservationHoldRequest;
import com.eventticketing.dto.reservation.ReservationResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ActiveProfiles("test")
@Transactional
@SpringBootTest
class ReservationServiceTest {

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private EventScheduleRepository eventScheduleRepository;

    @Autowired
    private SeatRepository seatRepository;

    @DisplayName("hold_success")
    @Test
    void hold_success() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        Seat seat = seatRepository.save(Seat.create("A1"));
        ReservationHoldRequest request = createHoldRequest(schedule.getId(), seat.getId());

        //when
        ReservationResponse response = reservationService.holdWithConditionalUpdate(member.getId(), request);

        //then
        Reservation reservation = reservationRepository.findById(response.id()).orElseThrow();

        assertThat(reservation.getMemberId()).isEqualTo(member.getId());
        assertThat(reservation.getScheduleId()).isEqualTo(schedule.getId());
        assertThat(reservation.getSeatId()).isEqualTo(seat.getId());
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.HOLD);
        assertThat(reservation.getHoldExpiredAt()).isNotNull();
    }

    @DisplayName("confirm_success")
    @Test
    void confirm_success() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        Seat seat = seatRepository.save(Seat.create("A1"));
        ReservationResponse holdResponse = reservationService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), seat.getId())
        );

        //when
        ReservationResponse response = reservationService.confirm(member.getId(), holdResponse.id());

        //then
        Reservation reservation = reservationRepository.findById(response.id()).orElseThrow();

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.RESERVED);
    }

    @DisplayName("expire_success")
    @Test
    void expire_success() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        Seat seat = seatRepository.save(Seat.create("A1"));
        ReservationResponse holdResponse = reservationService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), seat.getId())
        );

        //when
        ReservationResponse response = reservationService.expire(member.getId(), holdResponse.id());

        //then
        Reservation reservation = reservationRepository.findById(response.id()).orElseThrow();

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.EXPIRED);
    }

    @DisplayName("hold_alreadyHeldSeat_fail")
    @Test
    void hold_alreadyHeldSeat_fail() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        Seat seat = seatRepository.save(Seat.create("A1"));
        ReservationHoldRequest request = createHoldRequest(schedule.getId(), seat.getId());
        reservationService.holdWithConditionalUpdate(member.getId(), request);

        //when then
        assertThatThrownBy(() -> reservationService.holdWithConditionalUpdate(member.getId(), request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Seat is not available.");
    }

    @DisplayName("hold_missingMember_fail")
    @Test
    void hold_missingMember_fail() {
        //given
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        Seat seat = seatRepository.save(Seat.create("A1"));
        ReservationHoldRequest request = createHoldRequest(schedule.getId(), seat.getId());

        //when then
        assertThatThrownBy(() -> reservationService.holdWithConditionalUpdate(1000L, request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Member not found.");
    }

    @DisplayName("hold_missingSchedule_fail")
    @Test
    void hold_missingSchedule_fail() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        Seat seat = seatRepository.save(Seat.create("A1"));
        ReservationHoldRequest request = createHoldRequest(1000L, seat.getId());

        //when then
        assertThatThrownBy(() -> reservationService.holdWithConditionalUpdate(member.getId(), request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event schedule not found.");
    }

    private EventSchedule createSchedule() {
        LocalDateTime startsAt = LocalDateTime.now().plusDays(1);
        return EventSchedule.create(1L, startsAt, startsAt.plusHours(2));
    }

    private ReservationHoldRequest createHoldRequest(Long scheduleId, Long seatId) {
        return ReservationHoldRequest.builder()
                .scheduleId(scheduleId)
                .seatId(seatId)
                .build();
    }
}
