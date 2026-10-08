package com.eventticketing.user.service;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;
import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.core.reservation.ReservationStatus;

import com.eventticketing.core.reservation.ReservationRepository;

import com.eventticketing.core.event.Event;
import com.eventticketing.core.event.EventRepository;
import com.eventticketing.core.event.EventSchedule;
import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.core.member.Member;
import com.eventticketing.core.member.MemberRepository;
import com.eventticketing.core.payment.Payment;
import com.eventticketing.core.payment.PaymentCancellationType;
import com.eventticketing.core.payment.PaymentProvider;
import com.eventticketing.core.payment.PaymentRepository;
import com.eventticketing.core.payment.PaymentReservationFinalizer;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.core.payment.ledger.PaymentLedgerEntryRepository;
import com.eventticketing.core.payment.ledger.PaymentLedgerEntryType;
import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeatStatus;
import com.eventticketing.user.dto.reservation.ReservationHoldRequest;
import com.eventticketing.user.dto.reservation.ReservationResponse;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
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
    private ReservationConcurrencyExperimentService reservationConcurrencyExperimentService;

    @Autowired
    private PaymentReservationFinalizer paymentReservationFinalizer;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private EventScheduleRepository eventScheduleRepository;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private ScheduleSeatRepository scheduleSeatRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private PaymentLedgerEntryRepository paymentLedgerEntryRepository;

    @PersistenceContext
    private EntityManager entityManager;

    @DisplayName("좌석 선점에 성공한다")
    @Test
    void hold_success() {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
        ReservationHoldRequest request = createHoldRequest(schedule.getId(), scheduleSeat.getId());

        ReservationResponse response = reservationConcurrencyExperimentService.holdWithConditionalUpdate(member.getId(), request);

        Reservation reservation = reservationRepository.findById(response.id()).orElseThrow();

        assertThat(reservation.getMemberId()).isEqualTo(member.getId());
        assertThat(reservation.getScheduleId()).isEqualTo(schedule.getId());
        assertThat(reservation.getScheduleSeatId()).isEqualTo(scheduleSeat.getId());
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.HOLD);
        assertThat(reservation.getHoldExpiredAt()).isNotNull();
    }

    @DisplayName("결제 완료 예약 확정에 성공한다")
    @Test
    void confirmPaid_success() {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
        ReservationResponse holdResponse = reservationConcurrencyExperimentService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );
        paymentPending(holdResponse.id());

        ReservationResponse response = reservationService.confirmPaid(member.getId(), holdResponse.id());

        Reservation reservation = reservationRepository.findById(response.id()).orElseThrow();

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.RESERVED);
    }

    @DisplayName("결제 시작 후 선점 시간이 지나도 PAYMENT_PENDING 예약은 확정한다")
    @Test
    void confirmPaid_paymentPendingAfterHoldExpiration_success() {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
        ReservationResponse holdResponse = reservationConcurrencyExperimentService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );
        Reservation reservation = reservationRepository.findById(holdResponse.id()).orElseThrow();
        reservation.paymentPending();
        ReflectionTestUtils.setField(reservation, "holdExpiredAt", LocalDateTime.now().minusSeconds(1));

        ReservationResponse response = reservationService.confirmPaid(member.getId(), holdResponse.id());

        Reservation confirmedReservation = reservationRepository.findById(response.id()).orElseThrow();
        ScheduleSeat reservedSeat = scheduleSeatRepository.findById(scheduleSeat.getId()).orElseThrow();

        assertThat(confirmedReservation.getStatus()).isEqualTo(ReservationStatus.RESERVED);
        assertThat(reservedSeat.getStatus()).isEqualTo(ScheduleSeatStatus.RESERVED);
    }

    @DisplayName("결제 완료(RESERVED) 예약은 취소 API로 취소할 수 없다")
    @Test
    void cancel_reservedReservation_fail() {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
        ReservationResponse holdResponse = reservationConcurrencyExperimentService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );
        paymentPending(holdResponse.id());
        reservationService.confirmPaid(member.getId(), holdResponse.id());

        assertThatThrownBy(() -> reservationService.cancel(member.getId(), holdResponse.id()))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.RESERVATION_NOT_CANCELABLE);
    }

    @DisplayName("확정 전 선점(HOLD) 상태인 예약도 취소할 수 있다")
    @Test
    void cancel_holdReservation_success() {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
        ReservationResponse holdResponse = reservationConcurrencyExperimentService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );

        ReservationResponse response = reservationService.cancel(member.getId(), holdResponse.id());

        Reservation reservation = reservationRepository.findById(response.id()).orElseThrow();
        ScheduleSeat canceledSeat = scheduleSeatRepository.findById(scheduleSeat.getId()).orElseThrow();

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CANCELED);
        assertThat(canceledSeat.getStatus()).isEqualTo(ScheduleSeatStatus.AVAILABLE);
    }

    @DisplayName("결제 승인 처리 중인 PAYMENT_PENDING 예약은 일반 취소할 수 없다")
    @Test
    void cancel_paymentPendingReservation_failWithoutReleasingSeat() {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
        ReservationResponse holdResponse = reservationConcurrencyExperimentService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );
        Reservation reservation = reservationRepository.findById(holdResponse.id()).orElseThrow();
        Payment payment = paymentRepository.save(Payment.ready(
                member.getId(), reservation.getId(), "order-pending", 10000L, PaymentProvider.TOSS));
        payment.confirming("payment-key");
        reservation.paymentPending();

        assertThatThrownBy(() -> reservationService.cancel(member.getId(), reservation.getId()))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.RESERVATION_NOT_CANCELABLE);

        entityManager.flush();
        entityManager.clear();

        assertThat(reservationRepository.findById(reservation.getId()).orElseThrow().getStatus())
                .isEqualTo(ReservationStatus.PAYMENT_PENDING);
        assertThat(paymentRepository.findById(payment.getId()).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.CONFIRMING);
        assertThat(scheduleSeatRepository.findById(scheduleSeat.getId()).orElseThrow().getStatus())
                .isEqualTo(ScheduleSeatStatus.HOLD);
    }

    @DisplayName("다른 회원의 예약 취소는 실패한다")
    @Test
    void cancel_notOwner_fail() {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        Member otherMember = memberRepository.save(Member.create("member2", "1234", "test", "01022222222"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
        ReservationResponse holdResponse = reservationConcurrencyExperimentService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );

        assertThatThrownBy(() -> reservationService.cancel(otherMember.getId(), holdResponse.id()))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.RESERVATION_NOT_FOUND);
    }

    @DisplayName("이미 만료된 예약은 취소할 수 없다")
    @Test
    void cancel_expiredReservation_fail() {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
        ReservationResponse holdResponse = reservationConcurrencyExperimentService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );
        Reservation reservation = reservationRepository.findById(holdResponse.id()).orElseThrow();
        reservation.expire();

        assertThatThrownBy(() -> reservationService.cancel(member.getId(), holdResponse.id()))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.RESERVATION_NOT_CANCELABLE);
    }

    @DisplayName("내 예약 목록 조회에 성공한다")
    @Test
    void getMyReservations_success() {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        Event event = eventRepository.save(Event.create("Spring Concert", 1L));
        // 판매 마감 검사 때문에 회차는 미래여야 선점할 수 있다. 분 단위로 잘라 표시 값 비교가 안정적이게 한다.
        LocalDateTime startsAt = LocalDateTime.now().plusDays(1).withSecond(0).withNano(0);
        EventSchedule schedule = eventScheduleRepository.save(
                EventSchedule.create(event.getId(), startsAt, startsAt.plusHours(2)));
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
        ReservationResponse holdResponse = reservationConcurrencyExperimentService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );

        var response = reservationService.getMyReservations(member.getId(), PageRequest.of(0, 20));

        assertThat(response.content()).hasSize(1);
        assertThat(response.content().get(0).id()).isEqualTo(holdResponse.id());
        assertThat(response.content().get(0).eventTitle()).isEqualTo("Spring Concert");
        assertThat(response.content().get(0).scheduleStartsAt()).isEqualTo(startsAt);
        assertThat(response.content().get(0).seatNumber()).isEqualTo("A1");
        assertThat(response.totalElements()).isEqualTo(1);
    }

    @DisplayName("예약 상세 조회에 성공한다")
    @Test
    void getReservation_success() {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
        ReservationResponse holdResponse = reservationConcurrencyExperimentService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );

        ReservationResponse response = reservationService.getReservation(member.getId(), holdResponse.id());

        assertThat(response.id()).isEqualTo(holdResponse.id());
        assertThat(response.memberId()).isEqualTo(member.getId());
        assertThat(response.status()).isEqualTo(ReservationStatus.HOLD);
    }

    @DisplayName("다른 회원의 예약 상세 조회는 실패한다")
    @Test
    void getReservation_notOwner_fail() {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        Member otherMember = memberRepository.save(Member.create("member2", "1234", "test", "01022222222"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
        ReservationResponse holdResponse = reservationConcurrencyExperimentService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );

        assertThatThrownBy(() -> reservationService.getReservation(otherMember.getId(), holdResponse.id()))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.RESERVATION_NOT_FOUND);
    }

    @DisplayName("이미 선점된 좌석이면 선점에 실패한다")
    @Test
    void hold_alreadyHeldSeat_fail() {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
        ReservationHoldRequest request = createHoldRequest(schedule.getId(), scheduleSeat.getId());
        reservationConcurrencyExperimentService.holdWithConditionalUpdate(member.getId(), request);

        assertThatThrownBy(() -> reservationConcurrencyExperimentService.holdWithConditionalUpdate(member.getId(), request))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SCHEDULE_SEAT_NOT_AVAILABLE);
    }

    @DisplayName("비교용 두 선점 방식은 다른 회차의 좌석을 400 회차 불일치 코드로 거절한다")
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void hold_wrongScheduleSeat_fail(boolean pessimistic) {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        EventSchedule otherSchedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat foreignSeat = scheduleSeatRepository.save(ScheduleSeat.create(otherSchedule.getId(), "A1", 10000L));
        ReservationHoldRequest request = createHoldRequest(schedule.getId(), foreignSeat.getId());
        assertThatThrownBy(() -> {
            if (pessimistic) {
                reservationConcurrencyExperimentService.holdWithPessimisticLock(member.getId(), request);
            } else {
                reservationConcurrencyExperimentService.holdWithConditionalUpdate(member.getId(), request);
            }
        }).isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SCHEDULE_SEAT_MISMATCH);
        assertThat(scheduleSeatRepository.findById(foreignSeat.getId()).orElseThrow().getStatus())
                .isEqualTo(ScheduleSeatStatus.AVAILABLE);
    }

    @DisplayName("존재하지 않는 회원이면 좌석 선점에 실패한다")
    @Test
    void hold_missingMember_fail() {
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
        ReservationHoldRequest request = createHoldRequest(schedule.getId(), scheduleSeat.getId());

        assertThatThrownBy(() -> reservationConcurrencyExperimentService.holdWithConditionalUpdate(1000L, request))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.MEMBER_NOT_FOUND);
    }

    @DisplayName("존재하지 않는 스케줄이면 좌석 선점에 실패한다")
    @Test
    void hold_missingSchedule_fail() {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(1L, "A1", 10000L));
        ReservationHoldRequest request = createHoldRequest(1000L, scheduleSeat.getId());

        assertThatThrownBy(() -> reservationConcurrencyExperimentService.holdWithConditionalUpdate(member.getId(), request))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.EVENT_SCHEDULE_NOT_FOUND);
    }

    @DisplayName("환불 마무리는 결제 CANCELED, 예약 REFUNDED, 좌석 AVAILABLE을 한 트랜잭션으로 반영한다")
    @Test
    void finalizeRefund_success() {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
        ReservationResponse holdResponse = reservationConcurrencyExperimentService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );
        paymentPending(holdResponse.id());
        reservationService.confirmPaid(member.getId(), holdResponse.id());
        Payment payment = savedCancelingPayment(member.getId(), holdResponse.id());

        Payment result = paymentReservationFinalizer.finalizeRefund(payment.getId());

        Reservation reservation = reservationRepository.findById(holdResponse.id()).orElseThrow();
        ScheduleSeat refundedSeat = scheduleSeatRepository.findById(scheduleSeat.getId()).orElseThrow();

        assertThat(result.getStatus()).isEqualTo(PaymentStatus.CANCELED);
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.REFUNDED);
        assertThat(refundedSeat.getStatus()).isEqualTo(ScheduleSeatStatus.AVAILABLE);
        assertThat(paymentLedgerEntryRepository.findByPaymentIdAndEntryType(
                payment.getId(), PaymentLedgerEntryType.REFUND)).isPresent();
    }

    @DisplayName("환불 마무리를 다시 호출해도 멱등하게 동일 상태를 유지한다")
    @Test
    void finalizeRefund_idempotent() {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
        ReservationResponse holdResponse = reservationConcurrencyExperimentService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );
        paymentPending(holdResponse.id());
        reservationService.confirmPaid(member.getId(), holdResponse.id());
        Payment payment = savedCancelingPayment(member.getId(), holdResponse.id());

        paymentReservationFinalizer.finalizeRefund(payment.getId());
        Payment result = paymentReservationFinalizer.finalizeRefund(payment.getId());

        Reservation reservation = reservationRepository.findById(holdResponse.id()).orElseThrow();
        ScheduleSeat refundedSeat = scheduleSeatRepository.findById(scheduleSeat.getId()).orElseThrow();

        assertThat(result.getStatus()).isEqualTo(PaymentStatus.CANCELED);
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.REFUNDED);
        assertThat(refundedSeat.getStatus()).isEqualTo(ScheduleSeatStatus.AVAILABLE);
        assertThat(paymentLedgerEntryRepository.findAllByEntryType(
                PaymentLedgerEntryType.REFUND, PageRequest.of(0, 10))).hasSize(1);
    }

    @DisplayName("승인된 결제 복구는 PAYMENT_PENDING 예약을 RESERVED로 확정한다")
    @Test
    void finalizeApprovedPayment_success() {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
        ReservationResponse holdResponse = reservationConcurrencyExperimentService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );
        paymentPending(holdResponse.id());
        Payment payment = paymentRepository.save(approvedPayment(member.getId(), holdResponse.id()));

        Payment result = paymentReservationFinalizer.finalizeApprovedPayment(payment.getId());

        Reservation reservation = reservationRepository.findById(holdResponse.id()).orElseThrow();
        ScheduleSeat reservedSeat = scheduleSeatRepository.findById(scheduleSeat.getId()).orElseThrow();

        assertThat(result.getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.RESERVED);
        assertThat(reservedSeat.getStatus()).isEqualTo(ScheduleSeatStatus.RESERVED);
    }

    @DisplayName("보상 취소 마무리는 HOLD 예약을 CANCELED로 닫고 좌석을 반환한다")
    @Test
    void finalizeFulfillmentCompensation_holdReservation_success() {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
        ReservationResponse holdResponse = reservationConcurrencyExperimentService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );
        Payment payment = savedCancelingPayment(
                member.getId(),
                holdResponse.id(),
                PaymentCancellationType.FULFILLMENT_COMPENSATION
        );

        Payment result = paymentReservationFinalizer.finalizeFulfillmentCompensation(payment.getId());

        Reservation reservation = reservationRepository.findById(holdResponse.id()).orElseThrow();
        ScheduleSeat releasedSeat = scheduleSeatRepository.findById(scheduleSeat.getId()).orElseThrow();

        assertThat(result.getStatus()).isEqualTo(PaymentStatus.CANCELED);
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CANCELED);
        assertThat(releasedSeat.getStatus()).isEqualTo(ScheduleSeatStatus.AVAILABLE);
        assertThat(paymentLedgerEntryRepository.findByPaymentIdAndEntryType(
                payment.getId(), PaymentLedgerEntryType.REFUND)).isPresent();
    }

    @DisplayName("보상 취소 마무리는 이미 만료된 예약의 좌석을 다시 건드리지 않는다")
    @Test
    void finalizeFulfillmentCompensation_expiredReservation_doesNotReleaseCurrentHold() {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
        ReservationResponse holdResponse = reservationConcurrencyExperimentService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );
        Payment payment = savedCancelingPayment(
                member.getId(),
                holdResponse.id(),
                PaymentCancellationType.FULFILLMENT_COMPENSATION
        );
        Reservation expiredReservation = reservationRepository.findById(holdResponse.id()).orElseThrow();
        expiredReservation.expire();
        scheduleSeat.hold();

        Payment result = paymentReservationFinalizer.finalizeFulfillmentCompensation(payment.getId());

        Reservation reservation = reservationRepository.findById(holdResponse.id()).orElseThrow();
        ScheduleSeat currentSeat = scheduleSeatRepository.findById(scheduleSeat.getId()).orElseThrow();

        assertThat(result.getStatus()).isEqualTo(PaymentStatus.CANCELED);
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.EXPIRED);
        assertThat(currentSeat.getStatus()).isEqualTo(ScheduleSeatStatus.HOLD);
    }

    @DisplayName("confirm 실패 마무리는 결제 CONFIRM_FAILED와 예약 HOLD 복원을 함께 반영한다")
    @Test
    void releaseConfirmFailed_success() {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
        ReservationResponse holdResponse = reservationConcurrencyExperimentService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );
        paymentPending(holdResponse.id());
        Payment payment = savedConfirmingPayment(member.getId(), holdResponse.id());

        Payment result = paymentReservationFinalizer.releaseConfirmFailed(payment.getId());

        Reservation reservation = reservationRepository.findById(holdResponse.id()).orElseThrow();
        ScheduleSeat seat = scheduleSeatRepository.findById(scheduleSeat.getId()).orElseThrow();

        assertThat(result.getStatus()).isEqualTo(PaymentStatus.CONFIRM_FAILED);
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.HOLD);
        // 좌석 반환은 만료 스케줄러에 위임하므로 여기서는 HOLD를 유지한다.
        assertThat(seat.getStatus()).isEqualTo(ScheduleSeatStatus.HOLD);
    }

    @DisplayName("confirm 실패 마무리를 다시 호출해도 멱등하게 동일 상태를 유지한다")
    @Test
    void releaseConfirmFailed_idempotent() {
        Member member = memberRepository.save(Member.create("member1", "1234", "test", "01011111111"));
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
        ReservationResponse holdResponse = reservationConcurrencyExperimentService.holdWithConditionalUpdate(
                member.getId(),
                createHoldRequest(schedule.getId(), scheduleSeat.getId())
        );
        paymentPending(holdResponse.id());
        Payment payment = savedConfirmingPayment(member.getId(), holdResponse.id());

        paymentReservationFinalizer.releaseConfirmFailed(payment.getId());
        Payment result = paymentReservationFinalizer.releaseConfirmFailed(payment.getId());

        Reservation reservation = reservationRepository.findById(holdResponse.id()).orElseThrow();

        assertThat(result.getStatus()).isEqualTo(PaymentStatus.CONFIRM_FAILED);
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.HOLD);
    }

    private Payment savedCancelingPayment(Long memberId, Long reservationId) {
        return savedCancelingPayment(memberId, reservationId, PaymentCancellationType.USER_REFUND);
    }

    private Payment approvedPayment(Long memberId, Long reservationId) {
        Payment payment = Payment.ready(memberId, reservationId, "approved-order-" + reservationId, 10000L, PaymentProvider.TOSS);
        payment.confirming("approved-payment-key-" + reservationId);
        payment.approve("approved-payment-key-" + reservationId);
        return payment;
    }

    private Payment savedConfirmingPayment(Long memberId, Long reservationId) {
        Payment payment = Payment.ready(memberId, reservationId, "order-" + reservationId, 10000L, PaymentProvider.TOSS);
        payment.confirming("payment-key-" + reservationId);
        return paymentRepository.save(payment);
    }

    private void paymentPending(Long reservationId) {
        reservationRepository.findById(reservationId).orElseThrow().paymentPending();
    }

    private Payment savedCancelingPayment(
            Long memberId,
            Long reservationId,
            PaymentCancellationType cancellationType
    ) {
        Payment payment = Payment.ready(memberId, reservationId, "order-" + reservationId, 10000L, PaymentProvider.TOSS);
        payment.confirming("payment-key-" + reservationId);
        payment.approve("payment-key-" + reservationId);
        payment.canceling(cancellationType);
        return paymentRepository.save(payment);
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
