package com.seatflow.seatflow.domain.reservation;

import com.seatflow.seatflow.domain.member.Member;
import com.seatflow.seatflow.domain.member.MemberRepository;
import com.seatflow.seatflow.domain.seat.Seat;
import com.seatflow.seatflow.domain.seat.SeatRepository;
import com.seatflow.seatflow.domain.seat.SeatStatus;
import com.seatflow.seatflow.dto.reservation.ReservationConfirmRequest;
import com.seatflow.seatflow.dto.reservation.ReservationHoldRequest;
import com.seatflow.seatflow.dto.reservation.ReservationResponse;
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
    private SeatRepository seatRepository;

    @DisplayName("좌석 선점에 성공한다.")
    @Test
    void hold_success() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        Seat seat = seatRepository.save(Seat.create("A1"));
        ReservationHoldRequest request = ReservationHoldRequest.builder()
                .seatId(seat.getId())
                .build();

        //when
        ReservationResponse response = reservationService.holdWithConditionalUpdate(member.getId(), request);

        //then
        Reservation reservation = reservationRepository.findById(response.id()).orElseThrow();
        Seat holdSeat = seatRepository.findById(seat.getId()).orElseThrow();

        assertThat(reservation.getMemberId()).isEqualTo(member.getId());
        assertThat(reservation.getSeatId()).isEqualTo(seat.getId());
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.HOLD);
        assertThat(reservation.getStartAt()).isNull();
        assertThat(reservation.getEndAt()).isNull();
        assertThat(reservation.getHoldExpiredAt()).isNotNull();
        assertThat(holdSeat.getStatus()).isEqualTo(SeatStatus.HOLD);
    }

    @DisplayName("선점 예약 확정에 성공한다.")
    @Test
    void confirm_success() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        Seat seat = seatRepository.save(Seat.create("A1"));
        ReservationResponse holdResponse = reservationService.holdWithConditionalUpdate(member.getId(), createHoldRequest(seat.getId()));
        LocalDateTime startAt = LocalDateTime.now().plusDays(1);
        ReservationConfirmRequest confirmRequest = ReservationConfirmRequest.builder()
                .startAt(startAt)
                .endAt(startAt.plusHours(2))
                .build();

        //when
        ReservationResponse response = reservationService.confirm(member.getId(), holdResponse.id(), confirmRequest);

        //then
        Reservation reservation = reservationRepository.findById(response.id()).orElseThrow();
        Seat reservedSeat = seatRepository.findById(seat.getId()).orElseThrow();

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.RESERVED);
        assertThat(reservation.getStartAt()).isEqualTo(confirmRequest.startAt());
        assertThat(reservation.getEndAt()).isEqualTo(confirmRequest.endAt());
        assertThat(reservedSeat.getStatus()).isEqualTo(SeatStatus.RESERVED);
    }

    @DisplayName("선점 예약 만료 처리에 성공한다.")
    @Test
    void expire_success() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        Seat seat = seatRepository.save(Seat.create("A1"));
        ReservationResponse holdResponse = reservationService.holdWithConditionalUpdate(member.getId(), createHoldRequest(seat.getId()));

        //when
        ReservationResponse response = reservationService.expire(member.getId(), holdResponse.id());

        //then
        Reservation reservation = reservationRepository.findById(response.id()).orElseThrow();
        Seat availableSeat = seatRepository.findById(seat.getId()).orElseThrow();

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.EXPIRED);
        assertThat(availableSeat.getStatus()).isEqualTo(SeatStatus.AVAILABLE);
    }

    @DisplayName("이미 선점된 좌석 선점에 실패한다.")
    @Test
    void hold_alreadyHeldSeat_fail() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        Seat seat = seatRepository.save(Seat.create("A1"));
        ReservationHoldRequest request = createHoldRequest(seat.getId());
        reservationService.holdWithConditionalUpdate(member.getId(), request);

        //when, then
        assertThatThrownBy(() -> reservationService.holdWithConditionalUpdate(member.getId(), request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Seat is not available.");
    }

    @DisplayName("존재하지 않는 회원의 좌석 선점에 실패한다.")
    @Test
    void hold_missingMember_fail() {
        //given
        Seat seat = seatRepository.save(Seat.create("A1"));
        ReservationHoldRequest request = createHoldRequest(seat.getId());

        //when, then
        assertThatThrownBy(() -> reservationService.holdWithConditionalUpdate(1000L, request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Member not found.");
    }

    @DisplayName("잘못된 예약 시간으로 예약 확정에 실패한다.")
    @Test
    void confirm_invalidPeriod_fail() {
        //given
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        Seat seat = seatRepository.save(Seat.create("A1"));
        ReservationResponse holdResponse = reservationService.holdWithConditionalUpdate(member.getId(), createHoldRequest(seat.getId()));
        LocalDateTime startAt = LocalDateTime.now().plusDays(1);
        ReservationConfirmRequest request = ReservationConfirmRequest.builder()
                .startAt(startAt)
                .endAt(startAt)
                .build();

        //when, then
        assertThatThrownBy(() -> reservationService.confirm(member.getId(), holdResponse.id(), request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Reservation startAt must be before endAt.");
    }

    private ReservationHoldRequest createHoldRequest(Long seatId) {
        return ReservationHoldRequest.builder()
                .seatId(seatId)
                .build();
    }
}
