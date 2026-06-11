package com.eventticketing.domain.reservation;

import com.eventticketing.domain.event.EventSchedule;
import com.eventticketing.domain.event.EventScheduleRepository;
import com.eventticketing.domain.member.Member;
import com.eventticketing.domain.member.MemberRepository;
import com.eventticketing.domain.scheduleseat.ScheduleSeat;
import com.eventticketing.domain.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.domain.scheduleseat.ScheduleSeatStatus;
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
    private ScheduleSeatRepository scheduleSeatRepository;

    @DisplayName("좌석 선점에 성공한다")
    @Test
    void hold_success() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1"));
        ReservationHoldRequest request = createHoldRequest(schedule.getId(), scheduleSeat.getId());

        //when
        ReservationResponse response = reservationService.holdWithConditionalUpdate(member.getId(), request);

        //then
        Reservation reservation = reservationRepository.findById(response.id()).orElseThrow();

        assertThat(reservation.getMemberId()).isEqualTo(member.getId());
        assertThat(reservation.getScheduleId()).isEqualTo(schedule.getId());
        assertThat(reservation.getScheduleSeatId()).isEqualTo(scheduleSeat.getId());
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.HOLD);
        assertThat(reservation.getHoldExpiredAt()).isNotNull();
    }

    @DisplayName("예약 확정에 성공한다")
    @Test
    void confirm_success() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1"));
        ReservationResponse holdResponse = reservationService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );

        //when
        ReservationResponse response = reservationService.confirm(member.getId(), holdResponse.id());

        //then
        Reservation reservation = reservationRepository.findById(response.id()).orElseThrow();

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.RESERVED);
    }

    @DisplayName("예약 만료에 성공한다")
    @Test
    void expire_success() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1"));
        ReservationResponse holdResponse = reservationService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );

        //when
        ReservationResponse response = reservationService.expire(member.getId(), holdResponse.id());

        //then
        Reservation reservation = reservationRepository.findById(response.id()).orElseThrow();

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.EXPIRED);
    }

    @DisplayName("예약 취소에 성공하고 좌석이 다시 사용 가능 상태가 된다")
    @Test
    void cancel_success() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1"));
        ReservationResponse holdResponse = reservationService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );
        reservationService.confirm(member.getId(), holdResponse.id());

        //when
        ReservationResponse response = reservationService.cancel(member.getId(), holdResponse.id());

        //then
        Reservation reservation = reservationRepository.findById(response.id()).orElseThrow();
        ScheduleSeat canceledSeat = scheduleSeatRepository.findById(scheduleSeat.getId()).orElseThrow();

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CANCELED);
        assertThat(canceledSeat.getStatus()).isEqualTo(ScheduleSeatStatus.AVAILABLE);
    }

    @DisplayName("확정 전 선점(HOLD) 상태인 예약도 취소할 수 있다")
    @Test
    void cancel_holdReservation_success() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1"));
        ReservationResponse holdResponse = reservationService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );

        //when
        ReservationResponse response = reservationService.cancel(member.getId(), holdResponse.id());

        //then
        Reservation reservation = reservationRepository.findById(response.id()).orElseThrow();
        ScheduleSeat canceledSeat = scheduleSeatRepository.findById(scheduleSeat.getId()).orElseThrow();

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CANCELED);
        assertThat(canceledSeat.getStatus()).isEqualTo(ScheduleSeatStatus.AVAILABLE);
    }

    @DisplayName("다른 회원의 예약 취소는 실패한다")
    @Test
    void cancel_notOwner_fail() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        Member otherMember = memberRepository.save(Member.create("member2", "1234", "test", "01022222222"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1"));
        ReservationResponse holdResponse = reservationService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );

        //when then
        assertThatThrownBy(() -> reservationService.cancel(otherMember.getId(), holdResponse.id()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Reservation not found.");
    }

    @DisplayName("이미 만료된 예약은 취소할 수 없다")
    @Test
    void cancel_expiredReservation_fail() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1"));
        ReservationResponse holdResponse = reservationService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );
        reservationService.expire(member.getId(), holdResponse.id());

        //when then
        assertThatThrownBy(() -> reservationService.cancel(member.getId(), holdResponse.id()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Only hold or reserved reservation can be canceled.");
    }

    @DisplayName("내 예약 목록 조회에 성공한다")
    @Test
    void getMyReservations_success() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1"));
        ReservationResponse holdResponse = reservationService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );

        //when
        var responses = reservationService.getMyReservations(member.getId());

        //then
        assertThat(responses).hasSize(1);
        assertThat(responses.get(0).id()).isEqualTo(holdResponse.id());
        assertThat(responses.get(0).memberId()).isEqualTo(member.getId());
    }

    @DisplayName("예약 상세 조회에 성공한다")
    @Test
    void getReservation_success() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1"));
        ReservationResponse holdResponse = reservationService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );

        //when
        ReservationResponse response = reservationService.getReservation(member.getId(), holdResponse.id());

        //then
        assertThat(response.id()).isEqualTo(holdResponse.id());
        assertThat(response.memberId()).isEqualTo(member.getId());
        assertThat(response.status()).isEqualTo(ReservationStatus.HOLD);
    }

    @DisplayName("다른 회원의 예약 상세 조회는 실패한다")
    @Test
    void getReservation_notOwner_fail() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        Member otherMember = memberRepository.save(Member.create("member2", "1234", "test", "01022222222"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1"));
        ReservationResponse holdResponse = reservationService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );

        //when then
        assertThatThrownBy(() -> reservationService.getReservation(otherMember.getId(), holdResponse.id()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Reservation not found.");
    }

    @DisplayName("이미 선점된 좌석이면 선점에 실패한다")
    @Test
    void hold_alreadyHeldSeat_fail() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1"));
        ReservationHoldRequest request = createHoldRequest(schedule.getId(), scheduleSeat.getId());
        reservationService.holdWithConditionalUpdate(member.getId(), request);

        //when then
        assertThatThrownBy(() -> reservationService.holdWithConditionalUpdate(member.getId(), request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Schedule seat is not available.");
    }

    @DisplayName("존재하지 않는 회원이면 좌석 선점에 실패한다")
    @Test
    void hold_missingMember_fail() {
        //given
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1"));
        ReservationHoldRequest request = createHoldRequest(schedule.getId(), scheduleSeat.getId());

        //when then
        assertThatThrownBy(() -> reservationService.holdWithConditionalUpdate(1000L, request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Member not found.");
    }

    @DisplayName("존재하지 않는 스케줄이면 좌석 선점에 실패한다")
    @Test
    void hold_missingSchedule_fail() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(1L, "A1"));
        ReservationHoldRequest request = createHoldRequest(1000L, scheduleSeat.getId());

        //when then
        assertThatThrownBy(() -> reservationService.holdWithConditionalUpdate(member.getId(), request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event schedule not found.");
    }

    private EventSchedule createSchedule() {
        LocalDateTime startsAt = LocalDateTime.now().plusDays(1);
        return EventSchedule.create(1L, startsAt, startsAt.plusHours(2));
    }

    private ReservationHoldRequest createHoldRequest(Long scheduleId, Long scheduleSeatId) {
        return ReservationHoldRequest.builder()
                .scheduleId(scheduleId)
                .scheduleSeatId(scheduleSeatId)
                .build();
    }
}
