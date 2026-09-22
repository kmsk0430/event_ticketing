package com.eventticketing.admin.service;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.admin.dto.payment.SalesGroupBy;
import com.eventticketing.admin.dto.payment.SalesSummaryResponse;
import com.eventticketing.core.event.Event;
import com.eventticketing.core.event.EventRepository;
import com.eventticketing.core.event.EventSchedule;
import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.core.payment.Payment;
import com.eventticketing.core.payment.PaymentCancellationType;
import com.eventticketing.core.payment.ledger.PaymentLedgerRecorder;
import com.eventticketing.core.payment.PaymentProvider;
import com.eventticketing.core.payment.PaymentRepository;
import com.eventticketing.core.payment.gateway.PaymentMethodDetails;
import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.core.reservation.ReservationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ActiveProfiles("test")
@Transactional
@SpringBootTest
class SalesAggregationServiceTest {

    @Autowired
    private SalesAggregationService salesAggregationService;

    @Autowired
    private PaymentLedgerRecorder ledgerRecorder;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private EventScheduleRepository scheduleRepository;

    private Long eventId;
    private Long scheduleId;

    @BeforeEach
    void setUp() {
        Event event = eventRepository.save(Event.create("Sales Concert", 1L));
        EventSchedule schedule = scheduleRepository.save(EventSchedule.create(
                event.getId(), LocalDateTime.now().plusDays(10), LocalDateTime.now().plusDays(10).plusHours(2)));
        Reservation reservation = reservationRepository.save(Reservation.hold(1L, schedule.getId(), 1L));
        Payment payment = paymentRepository.save(Payment.ready(
                1L, reservation.getId(), "sales-order", 10000L, PaymentProvider.TOSS));
        payment.confirming("payment-key");
        payment.approve("payment-key", new PaymentMethodDetails(
                "CARD", null, null, null, null, null, null, null, null));
        ledgerRecorder.recordApproval(payment);
        payment.canceling(PaymentCancellationType.USER_REFUND);
        payment.cancel();
        ledgerRecorder.recordRefund(payment);

        eventId = event.getId();
        scheduleId = schedule.getId();
    }

    @DisplayName("이벤트별 승인·환불·순매출을 집계한다")
    @Test
    void summarizeByEvent() {
        SalesSummaryResponse response = salesAggregationService.summarize(
                LocalDate.now(), LocalDate.now(), SalesGroupBy.EVENT);

        assertThat(response.approvalAmount()).isEqualTo(10000L);
        assertThat(response.refundAmount()).isEqualTo(10000L);
        assertThat(response.netSales()).isZero();
        assertThat(response.approvalCount()).isEqualTo(1L);
        assertThat(response.refundCount()).isEqualTo(1L);
        assertThat(response.breakdowns()).singleElement().satisfies(row -> {
            assertThat(row.eventId()).isEqualTo(eventId);
            assertThat(row.label()).isEqualTo("Sales Concert");
            assertThat(row.netSales()).isZero();
        });
    }

    @DisplayName("회차별 매출은 이벤트와 회차 식별 정보를 포함한다")
    @Test
    void summarizeBySchedule() {
        SalesSummaryResponse response = salesAggregationService.summarize(
                LocalDate.now(), LocalDate.now(), SalesGroupBy.SCHEDULE);

        assertThat(response.breakdowns()).singleElement().satisfies(row -> {
            assertThat(row.eventId()).isEqualTo(eventId);
            assertThat(row.scheduleId()).isEqualTo(scheduleId);
            assertThat(row.startsAt()).isNotNull();
        });
    }

    @DisplayName("결제 수단별 매출은 PG사와 결제 수단 조합으로 집계한다")
    @Test
    void summarizeByPaymentMethod() {
        SalesSummaryResponse response = salesAggregationService.summarize(
                LocalDate.now(), LocalDate.now(), SalesGroupBy.PAYMENT_METHOD);

        assertThat(response.breakdowns()).singleElement().satisfies(row -> {
            assertThat(row.provider()).isEqualTo("TOSS");
            assertThat(row.paymentMethod()).isEqualTo("CARD");
            assertThat(row.approvalAmount()).isEqualTo(10000L);
            assertThat(row.refundAmount()).isEqualTo(10000L);
        });
    }

    @DisplayName("조회 시작일이 종료일보다 늦으면 거절한다")
    @Test
    void summarize_invalidPeriod_rejected() {
        assertThatThrownBy(() -> salesAggregationService.summarize(
                LocalDate.now(), LocalDate.now().minusDays(1), SalesGroupBy.EVENT))
                .isInstanceOf(BusinessException.class)
                .hasMessage("from must be before or equal to to.");
    }
}
