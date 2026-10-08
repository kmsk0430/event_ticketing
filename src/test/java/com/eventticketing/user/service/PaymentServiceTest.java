package com.eventticketing.user.service;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;
import com.eventticketing.core.payment.PaymentCancellationType;
import com.eventticketing.core.payment.PaymentConfirmOperation;
import com.eventticketing.core.payment.PaymentMetrics;
import com.eventticketing.core.payment.PaymentProvider;
import com.eventticketing.core.payment.PaymentRefundOperation;
import com.eventticketing.core.payment.PaymentStatus;

import com.eventticketing.core.payment.Payment;
import com.eventticketing.core.payment.PaymentCancellationGatewayService;
import com.eventticketing.core.payment.PaymentRepository;
import com.eventticketing.core.payment.PaymentTransactionService;

import com.eventticketing.core.payment.failure.PaymentFailureType;
import com.eventticketing.core.payment.gateway.PaymentCancelResult;
import com.eventticketing.core.payment.gateway.PaymentConfirmResult;
import com.eventticketing.core.payment.gateway.PaymentGateway;
import com.eventticketing.core.payment.gateway.PaymentGatewayStatus;
import com.eventticketing.core.payment.gateway.PaymentLookupResult;
import com.eventticketing.core.payment.gateway.PaymentMethodDetails;
import com.eventticketing.core.payment.gateway.PaymentGatewayUncertainException;
import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.user.service.ReservationDisplayResolver;
import com.eventticketing.core.reservation.ReservationRepository;
import com.eventticketing.core.payment.PaymentReservationFinalizer;
import com.eventticketing.core.reservation.ReservationStatus;
import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.core.payment.PaymentConfirmRequest;
import com.eventticketing.user.dto.payment.PaymentReadyRequest;
import com.eventticketing.user.dto.payment.PaymentReadyResponse;
import com.eventticketing.user.dto.payment.PaymentResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private ReservationRepository reservationRepository;

    @Mock
    private PaymentReservationFinalizer paymentReservationFinalizer;

    @Mock
    private PaymentGateway paymentGateway;

    private PaymentCancellationGatewayService paymentCancellationGatewayService;

    @Mock
    private PaymentTransactionService paymentTransactionService;

    @Mock
    private ReservationDisplayResolver reservationDisplayResolver;

    @Mock
    private ScheduleSeatRepository scheduleSeatRepository;

    @Mock
    private com.eventticketing.core.event.EventScheduleRepository eventScheduleRepository;

    @Mock
    private com.eventticketing.core.reservation.ReservationHoldKeyManager reservationHoldKeyManager;

    private PaymentService paymentService;
    private PaymentQueryService paymentQueryService;

    private SimpleMeterRegistry meterRegistry;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient().when(eventScheduleRepository.findBookableStartsAtById(any())).thenReturn(Optional.of(LocalDateTime.now().plusDays(1)));
        meterRegistry = new SimpleMeterRegistry();
        paymentCancellationGatewayService = new PaymentCancellationGatewayService(paymentGateway);
        paymentService = new PaymentService(
                paymentRepository,
                reservationRepository,
                paymentReservationFinalizer,
                paymentGateway,
                paymentCancellationGatewayService,
                paymentTransactionService,
                scheduleSeatRepository,
                new PaymentMetrics(meterRegistry), eventScheduleRepository,
                reservationHoldKeyManager
        );
        paymentQueryService = new PaymentQueryService(
                paymentRepository,
                reservationRepository,
                reservationDisplayResolver
        );
        ReflectionTestUtils.setField(paymentService, "tossClientKey", "test_ck_sample");
        ReflectionTestUtils.setField(paymentService, "tossSuccessUrl", "http://localhost/success");
        ReflectionTestUtils.setField(paymentService, "tossFailUrl", "http://localhost/fail");
    }

    @Test
    @DisplayName("비활성 상품의 기존 HOLD는 결제 준비를 거절한다")
    void ready_inactiveProduct() {
        when(reservationRepository.findByIdAndMemberIdForUpdate(1L, 1L))
                .thenReturn(Optional.of(holdReservation(1L, 1L)));
        when(eventScheduleRepository.findBookableStartsAtById(any())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> paymentService.ready(1L, new PaymentReadyRequest(1L)))
                .isInstanceOf(BusinessException.class).hasFieldOrPropertyWithValue("errorCode", ErrorCode.EVENT_SCHEDULE_NOT_FOUND);
        verify(paymentRepository, never()).save(any());
    }

    @Test
    @DisplayName("스케줄러 실행 전후 만료 예약의 결제 준비는 같은 만료 코드로 거절한다")
    void ready_expiredHoldBeforeAndAfterScheduler() {
        for (boolean schedulerRan : new boolean[]{false, true}) {
            Reservation reservation = holdReservation(1L, 1L);
            ReflectionTestUtils.setField(reservation, "holdExpiredAt", LocalDateTime.now().minusMinutes(1));
            if (schedulerRan) reservation.expire();
            when(reservationRepository.findByIdAndMemberIdForUpdate(1L, 1L)).thenReturn(Optional.of(reservation));
            assertThatThrownBy(() -> paymentService.ready(1L, new PaymentReadyRequest(1L)))
                    .isInstanceOf(BusinessException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.RESERVATION_HOLD_EXPIRED);
        }
        verify(paymentRepository, never()).save(any());
    }

    @Test
    @DisplayName("만료 이외 상태는 시각이 지나도 결제 불가 코드로 거절하고 재선택으로 오인하지 않는다")
    void ready_nonHoldStatesAreNotExpiry() {
        for (ReservationStatus status : new ReservationStatus[]{ReservationStatus.PAYMENT_PENDING,
                ReservationStatus.RESERVED, ReservationStatus.CANCELED, ReservationStatus.REFUNDED}) {
            Reservation reservation = holdReservation(1L, 1L);
            ReflectionTestUtils.setField(reservation, "status", status);
            ReflectionTestUtils.setField(reservation, "holdExpiredAt", LocalDateTime.now().minusMinutes(1));
            when(reservationRepository.findByIdAndMemberIdForUpdate(1L, 1L)).thenReturn(Optional.of(reservation));
            assertThatThrownBy(() -> paymentService.ready(1L, new PaymentReadyRequest(1L)))
                    .isInstanceOf(BusinessException.class)
                    .hasFieldOrPropertyWithValue("errorCode", ErrorCode.RESERVATION_NOT_PAYABLE);
        }
        verify(paymentRepository, never()).save(any());
    }

    @DisplayName("Toss 결제 준비에 성공한다")
    @Test
    void ready_success() {
        //given
        Reservation reservation = holdReservation(1L, 1L);
        ScheduleSeat scheduleSeat = ScheduleSeat.create(1L, "A1", 12000L);
        when(reservationRepository.findByIdAndMemberIdForUpdate(1L, 1L)).thenReturn(Optional.of(reservation));
        when(scheduleSeatRepository.findById(1L)).thenReturn(Optional.of(scheduleSeat));
        when(paymentRepository.findAllByReservationIdAndStatusIn(eq(1L), any()))
                .thenReturn(List.of());
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> {
            Payment payment = invocation.getArgument(0);
            ReflectionTestUtils.setField(payment, "id", 10L);
            return payment;
        });

        //when
        PaymentReadyResponse response = paymentService.ready(1L, new PaymentReadyRequest(1L));

        //then
        assertThat(response.paymentId()).isEqualTo(10L);
        assertThat(response.reservationId()).isEqualTo(1L);
        assertThat(response.amount()).isEqualTo(12000L);
        assertThat(response.status()).isEqualTo(PaymentStatus.READY);
        assertThat(response.clientKey()).isEqualTo("test_ck_sample");
        assertThat(response.orderId()).startsWith("reservation-1-");
    }

    @DisplayName("첫 결제 준비는 남은 선점 시간에 5분을 더하고 좌석 키 TTL을 같이 늘린다")
    @Test
    void ready_extendsHoldAndKeyTtl() {
        Reservation reservation = holdReservation(1L, 1L);
        ReflectionTestUtils.setField(reservation, "createdAt", LocalDateTime.now().minusMinutes(4));
        ReflectionTestUtils.setField(reservation, "holdExpiredAt", LocalDateTime.now().plusMinutes(1));
        ReflectionTestUtils.setField(reservation, "holdToken", "token-1");
        when(reservationRepository.findByIdAndMemberIdForUpdate(1L, 1L)).thenReturn(Optional.of(reservation));
        when(scheduleSeatRepository.findById(1L)).thenReturn(Optional.of(ScheduleSeat.create(1L, "A1", 12000L)));
        when(paymentRepository.findAllByReservationIdAndStatusIn(eq(1L), any())).thenReturn(List.of());
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PaymentReadyResponse response = paymentService.ready(1L, new PaymentReadyRequest(1L));

        // 남은 1분에 5분을 더해 약 6분. "지금 + 5분"으로 다시 채우는 것이 아니다.
        assertThat(response.holdExpiredAt()).isBetween(LocalDateTime.now().plusMinutes(5).plusSeconds(50), LocalDateTime.now().plusMinutes(6).plusSeconds(5));
        assertThat(reservation.getHoldExpiredAt()).isEqualTo(response.holdExpiredAt());
        verify(reservationHoldKeyManager).extendIfOwned(eq(1L), eq(1L), eq("token-1"), argThat(ttl -> ttl.toSeconds() > 350));
    }

    @DisplayName("createdAt이 없는 예약은 연장 여부를 판정할 수 없어 연장하지 않는다")
    @Test
    void ready_doesNotExtendWithoutCreatedAt() {
        Reservation reservation = holdReservation(1L, 1L);
        LocalDateTime expiry = LocalDateTime.now().plusMinutes(1);
        ReflectionTestUtils.setField(reservation, "holdExpiredAt", expiry);
        when(reservationRepository.findByIdAndMemberIdForUpdate(1L, 1L)).thenReturn(Optional.of(reservation));
        when(scheduleSeatRepository.findById(1L)).thenReturn(Optional.of(ScheduleSeat.create(1L, "A1", 12000L)));
        when(paymentRepository.findAllByReservationIdAndStatusIn(eq(1L), any())).thenReturn(List.of());
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PaymentReadyResponse first = paymentService.ready(1L, new PaymentReadyRequest(1L));
        PaymentReadyResponse second = paymentService.ready(1L, new PaymentReadyRequest(1L));

        assertThat(first.holdExpiredAt()).isEqualTo(expiry);
        assertThat(second.holdExpiredAt()).isEqualTo(expiry);
    }

    @DisplayName("결제 준비가 거절되면(진행 중 결제 존재) 선점을 연장하지 않는다")
    @Test
    void ready_rejected_doesNotExtend() {
        Reservation reservation = holdReservation(1L, 1L);
        ReflectionTestUtils.setField(reservation, "createdAt", LocalDateTime.now().minusMinutes(1));
        LocalDateTime expiry = LocalDateTime.now().plusMinutes(4);
        ReflectionTestUtils.setField(reservation, "holdExpiredAt", expiry);
        Payment confirming = readyPayment(10L, 1L, 1L, "order-1", 12000L);
        confirming.confirming("pk");
        when(reservationRepository.findByIdAndMemberIdForUpdate(1L, 1L)).thenReturn(Optional.of(reservation));
        when(scheduleSeatRepository.findById(1L)).thenReturn(Optional.of(ScheduleSeat.create(1L, "A1", 12000L)));
        when(paymentRepository.findAllByReservationIdAndStatusIn(eq(1L), any())).thenReturn(List.of(confirming));

        assertThatThrownBy(() -> paymentService.ready(1L, new PaymentReadyRequest(1L)))
                .isInstanceOf(BusinessException.class);
        assertThat(reservation.getHoldExpiredAt()).isEqualTo(expiry);
        verify(reservationHoldKeyManager, never()).extendIfOwned(any(), any(), any(), any());
    }

    @DisplayName("공연이 시작된 회차의 결제 준비는 EVENT_SCHEDULE_CLOSED로 거절한다")
    @Test
    void ready_startedSchedule_closed() {
        when(reservationRepository.findByIdAndMemberIdForUpdate(1L, 1L)).thenReturn(Optional.of(holdReservation(1L, 1L)));
        when(eventScheduleRepository.findBookableStartsAtById(1L)).thenReturn(Optional.of(LocalDateTime.now().minusMinutes(1)));

        assertThatThrownBy(() -> paymentService.ready(1L, new PaymentReadyRequest(1L)))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.EVENT_SCHEDULE_CLOSED);
        verify(paymentRepository, never()).save(any());
    }

    @DisplayName("이미 연장된 선점은 결제 준비를 다시 눌러도 더 늘어나지 않는다")
    @Test
    void ready_extendsOnlyOnce() {
        Reservation reservation = holdReservation(1L, 1L);
        ReflectionTestUtils.setField(reservation, "createdAt", LocalDateTime.now().minusMinutes(1));
        // 생성 30초 뒤 연장된 상태(만료 = 지금 + 4분 30초, 원래 만료인 생성 + 5분 = 지금 + 4분보다 뒤)
        LocalDateTime alreadyExtended = LocalDateTime.now().plusMinutes(4).plusSeconds(30);
        ReflectionTestUtils.setField(reservation, "holdExpiredAt", alreadyExtended);
        when(reservationRepository.findByIdAndMemberIdForUpdate(1L, 1L)).thenReturn(Optional.of(reservation));
        when(scheduleSeatRepository.findById(1L)).thenReturn(Optional.of(ScheduleSeat.create(1L, "A1", 12000L)));
        when(paymentRepository.findAllByReservationIdAndStatusIn(eq(1L), any())).thenReturn(List.of());
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PaymentReadyResponse response = paymentService.ready(1L, new PaymentReadyRequest(1L));

        assertThat(response.holdExpiredAt()).isEqualTo(alreadyExtended);
    }

    @DisplayName("1회 연장은 생성 시각 기준 10분 상한 안에서 끝난다")
    @Test
    void ready_extensionStaysWithinTenMinutesFromCreation() {
        Reservation reservation = holdReservation(1L, 1L);
        // 생성 4분 뒤, 아직 연장되지 않은 상태(만료 = 생성 + 5분 = 지금 + 1분)
        LocalDateTime createdAt = LocalDateTime.now().minusMinutes(4);
        ReflectionTestUtils.setField(reservation, "createdAt", createdAt);
        ReflectionTestUtils.setField(reservation, "holdExpiredAt", createdAt.plusMinutes(5));
        when(reservationRepository.findByIdAndMemberIdForUpdate(1L, 1L)).thenReturn(Optional.of(reservation));
        when(scheduleSeatRepository.findById(1L)).thenReturn(Optional.of(ScheduleSeat.create(1L, "A1", 12000L)));
        when(paymentRepository.findAllByReservationIdAndStatusIn(eq(1L), any())).thenReturn(List.of());
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PaymentReadyResponse response = paymentService.ready(1L, new PaymentReadyRequest(1L));

        // 원래 만료(생성+5) + 5분 = 생성+10. 상한과 정확히 맞는다.
        assertThat(response.holdExpiredAt()).isEqualTo(createdAt.plusMinutes(Reservation.MAX_HOLD_MINUTES));
    }

    @DisplayName("동일 예약의 결제 준비 재요청은 기존 READY 결제를 그대로 반환한다")
    @Test
    void ready_reentry_returnsExistingPayment() {
        Reservation reservation = holdReservation(1L, 1L);
        ScheduleSeat scheduleSeat = ScheduleSeat.create(1L, "A1", 12000L);
        Payment existingPayment = Payment.ready(
                1L, 1L, "reservation-1-existing", 12000L, PaymentProvider.TOSS);
        ReflectionTestUtils.setField(existingPayment, "id", 10L);
        when(reservationRepository.findByIdAndMemberIdForUpdate(1L, 1L)).thenReturn(Optional.of(reservation));
        when(scheduleSeatRepository.findById(1L)).thenReturn(Optional.of(scheduleSeat));
        when(paymentRepository.findAllByReservationIdAndStatusIn(eq(1L), any()))
                .thenReturn(List.of(existingPayment));

        PaymentReadyResponse response = paymentService.ready(1L, new PaymentReadyRequest(1L));

        assertThat(response.paymentId()).isEqualTo(10L);
        assertThat(response.orderId()).isEqualTo("reservation-1-existing");
        assertThat(response.amount()).isEqualTo(12000L);
        verify(paymentRepository, never()).save(any());
    }

    @DisplayName("기존 결제가 승인 단계로 진행된 예약의 결제 준비 재요청은 거절한다")
    @Test
    void ready_reentry_progressedPayment_rejected() {
        Reservation reservation = holdReservation(1L, 1L);
        ScheduleSeat scheduleSeat = ScheduleSeat.create(1L, "A1", 12000L);
        Payment confirmingPayment = Payment.ready(
                1L, 1L, "reservation-1-existing", 12000L, PaymentProvider.TOSS);
        confirmingPayment.confirming("payment-key");
        when(reservationRepository.findByIdAndMemberIdForUpdate(1L, 1L)).thenReturn(Optional.of(reservation));
        when(scheduleSeatRepository.findById(1L)).thenReturn(Optional.of(scheduleSeat));
        when(paymentRepository.findAllByReservationIdAndStatusIn(eq(1L), any()))
                .thenReturn(List.of(confirmingPayment));

        assertThatThrownBy(() -> paymentService.ready(1L, new PaymentReadyRequest(1L)))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.PAYMENT_ALREADY_EXISTS);

        verify(paymentRepository, never()).save(any());
    }

    @DisplayName("기존 READY 결제 금액이 현재 좌석 금액과 다르면 재사용하지 않는다")
    @Test
    void ready_reentry_amountChanged_rejected() {
        Reservation reservation = holdReservation(1L, 1L);
        ScheduleSeat scheduleSeat = ScheduleSeat.create(1L, "A1", 13000L);
        Payment existingPayment = Payment.ready(
                1L, 1L, "reservation-1-existing", 12000L, PaymentProvider.TOSS);
        when(reservationRepository.findByIdAndMemberIdForUpdate(1L, 1L)).thenReturn(Optional.of(reservation));
        when(scheduleSeatRepository.findById(1L)).thenReturn(Optional.of(scheduleSeat));
        when(paymentRepository.findAllByReservationIdAndStatusIn(eq(1L), any()))
                .thenReturn(List.of(existingPayment));

        assertThatThrownBy(() -> paymentService.ready(1L, new PaymentReadyRequest(1L)))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.PAYMENT_READY_MISMATCH);

        verify(paymentRepository, never()).save(any());
    }

    @DisplayName("결제 금액이 다르면 Toss 승인 전에 실패한다")
    @Test
    void confirm_amountMismatch_fail() {
        //given
        when(paymentTransactionService.startConfirm(1L, new PaymentConfirmRequest("payment-key", "order-1", 9000L)))
                .thenThrow(new BusinessException(ErrorCode.PAYMENT_AMOUNT_MISMATCH));

        //when then
        assertThatThrownBy(() -> paymentService.confirm(
                1L,
                new PaymentConfirmRequest("payment-key", "order-1", 9000L)
        ))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.PAYMENT_AMOUNT_MISMATCH);
    }

    @DisplayName("Toss 결제 승인 후 예약을 확정한다")
    @Test
    void confirm_success() {
        //given
        PaymentMethodDetails methodDetails = cardMethodDetails();
        Payment approvedPayment = approvedPayment(
                10L,
                1L,
                1L,
                "order-1",
                10000L,
                "payment-key",
                methodDetails
        );
        when(paymentTransactionService.startConfirm(1L, new PaymentConfirmRequest("payment-key", "order-1", 10000L)))
                .thenReturn(new PaymentConfirmOperation(10L, 1L, 1L, "order-1", "payment-key", 10000L));
        when(paymentGateway.confirm("payment-key", "order-1", 10000L))
                .thenReturn(new PaymentConfirmResult("payment-key", "order-1", 10000L, methodDetails));
        when(paymentTransactionService.markApproved(10L, "payment-key", methodDetails)).thenReturn(approvedPayment);
        when(paymentReservationFinalizer.finalizeApprovedPayment(10L)).thenReturn(approvedPayment);

        //when
        PaymentConfirmOutcome outcome = paymentService.confirm(
                1L,
                new PaymentConfirmRequest("payment-key", "order-1", 10000L)
        );

        //then
        assertThat(outcome.reservationFinalized()).isTrue();
        assertThat(meterRegistry.counter("payment.confirm", "outcome", "finalized").count()).isEqualTo(1);
        PaymentResponse response = outcome.payment();
        assertThat(response.status()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(response.paymentKey()).isEqualTo("payment-key");
        assertThat(response.method()).isEqualTo("카드");
        assertThat(response.cardIssuerCode()).isEqualTo("61");
        assertThat(response.cardIssuerName()).isEqualTo("현대카드");
        assertThat(response.cardAcquirerCode()).isEqualTo("31");
        assertThat(response.cardAcquirerName()).isEqualTo("BC카드");
        assertThat(response.cardNumber()).isEqualTo("123456******7890");
        assertThat(response.receiptUrl()).isEqualTo("https://dashboard.tosspayments.com/receipt");
        verify(paymentReservationFinalizer).finalizeApprovedPayment(10L);
    }

    @DisplayName("이미 승인된 결제 재요청은 PG를 다시 승인하지 않고 예약 확정 결과를 반환한다")
    @Test
    void confirm_alreadyApproved_skipsGatewayConfirm() {
        Payment approvedPayment = approvedPayment(10L, 1L, 1L, "order-1", 10000L, "payment-key");
        PaymentConfirmRequest request = new PaymentConfirmRequest("payment-key", "order-1", 10000L);
        when(paymentTransactionService.startConfirm(1L, request))
                .thenReturn(new PaymentConfirmOperation(
                        10L, 1L, 1L, "order-1", "payment-key", 10000L, approvedPayment, false));
        when(paymentReservationFinalizer.finalizeApprovedPayment(10L)).thenReturn(approvedPayment);

        PaymentConfirmOutcome outcome = paymentService.confirm(1L, request);

        assertThat(outcome.reservationFinalized()).isTrue();
        assertThat(outcome.payment().status()).isEqualTo(PaymentStatus.APPROVED);
        verify(paymentGateway, never()).confirm(any(), any(), any());
        verify(paymentGateway, never()).getPayment(any());
        verify(paymentReservationFinalizer).finalizeApprovedPayment(10L);
    }

    @DisplayName("CONFIRMING 재요청은 PG confirm 대신 조회 결과로 승인과 예약 확정을 이어간다")
    @Test
    void confirm_alreadyConfirming_looksUpWithoutDuplicateConfirm() {
        Payment confirmingPayment = readyPayment(10L, 1L, 1L, "order-1", 10000L);
        confirmingPayment.confirming("payment-key");
        Payment approvedPayment = approvedPayment(10L, 1L, 1L, "order-1", 10000L, "payment-key");
        PaymentConfirmRequest request = new PaymentConfirmRequest("payment-key", "order-1", 10000L);
        when(paymentTransactionService.startConfirm(1L, request))
                .thenReturn(new PaymentConfirmOperation(
                        10L, 1L, 1L, "order-1", "payment-key", 10000L, confirmingPayment, false));
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult(
                        "payment-key", "order-1", 10000L, PaymentGatewayStatus.DONE));
        when(paymentTransactionService.markApproved(10L, "payment-key", null)).thenReturn(approvedPayment);
        when(paymentReservationFinalizer.finalizeApprovedPayment(10L)).thenReturn(approvedPayment);

        PaymentConfirmOutcome outcome = paymentService.confirm(1L, request);

        assertThat(outcome.reservationFinalized()).isTrue();
        verify(paymentGateway, never()).confirm(any(), any(), any());
        verify(paymentGateway).getPayment("payment-key");
        verify(paymentTransactionService).markApproved(10L, "payment-key", null);
    }

    @DisplayName("CONFIRMING 재요청의 PG 결과가 불명확하면 202용 처리 중 결과를 반환한다")
    @Test
    void confirm_alreadyConfirming_unknown_returnsPending() {
        Payment confirmingPayment = readyPayment(10L, 1L, 1L, "order-1", 10000L);
        confirmingPayment.confirming("payment-key");
        PaymentConfirmRequest request = new PaymentConfirmRequest("payment-key", "order-1", 10000L);
        when(paymentTransactionService.startConfirm(1L, request))
                .thenReturn(new PaymentConfirmOperation(
                        10L, 1L, 1L, "order-1", "payment-key", 10000L, confirmingPayment, false));
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult(
                        "payment-key", "order-1", 10000L, PaymentGatewayStatus.UNKNOWN));

        PaymentConfirmOutcome outcome = paymentService.confirm(1L, request);

        assertThat(outcome.reservationFinalized()).isFalse();
        assertThat(outcome.payment().status()).isEqualTo(PaymentStatus.CONFIRMING);
        verify(paymentGateway, never()).confirm(any(), any(), any());
        verify(paymentReservationFinalizer, never()).finalizeApprovedPayment(any());
    }

    @DisplayName("CONFIRMING 즉시 재조회가 NOT_FOUND여도 진행 중인 첫 승인과 경합하지 않게 상태를 유지한다")
    @Test
    void confirm_alreadyConfirming_notFound_keepsPending() {
        Payment confirmingPayment = readyPayment(10L, 1L, 1L, "order-1", 10000L);
        confirmingPayment.confirming("payment-key");
        PaymentConfirmRequest request = new PaymentConfirmRequest("payment-key", "order-1", 10000L);
        when(paymentTransactionService.startConfirm(1L, request))
                .thenReturn(new PaymentConfirmOperation(
                        10L, 1L, 1L, "order-1", "payment-key", 10000L, confirmingPayment, false));
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult(
                        "payment-key", null, null, PaymentGatewayStatus.NOT_FOUND));

        PaymentConfirmOutcome outcome = paymentService.confirm(1L, request);

        assertThat(outcome.reservationFinalized()).isFalse();
        assertThat(outcome.payment().status()).isEqualTo(PaymentStatus.CONFIRMING);
        verify(paymentGateway, never()).confirm(any(), any(), any());
        verify(paymentReservationFinalizer, never()).releaseConfirmFailed(any());
        verify(paymentTransactionService, never()).recordFailure(
                eq(10L), eq(PaymentFailureType.CONFIRM_FAILED), any());
    }

    @DisplayName("Toss 승인 요청이 실패했지만 조회 결과 승인 완료면 예약 확정으로 복구한다")
    @Test
    void confirm_gatewayFail_lookupDone_finalizeReservation() {
        //given
        Payment approvedPayment = approvedPayment(10L, 1L, 1L, "order-1", 10000L, "payment-key");
        RuntimeException gatewayException = new IllegalStateException("Toss confirm timeout.");
        when(paymentTransactionService.startConfirm(1L, new PaymentConfirmRequest("payment-key", "order-1", 10000L)))
                .thenReturn(new PaymentConfirmOperation(10L, 1L, 1L, "order-1", "payment-key", 10000L));
        doThrow(gatewayException).when(paymentGateway).confirm("payment-key", "order-1", 10000L);
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult("payment-key", "order-1", 10000L, PaymentGatewayStatus.DONE));
        when(paymentTransactionService.markApproved(10L, "payment-key", null)).thenReturn(approvedPayment);
        when(paymentReservationFinalizer.finalizeApprovedPayment(10L)).thenReturn(approvedPayment);

        //when
        PaymentConfirmOutcome outcome = paymentService.confirm(
                1L,
                new PaymentConfirmRequest("payment-key", "order-1", 10000L)
        );

        //then
        assertThat(outcome.reservationFinalized()).isTrue();
        assertThat(outcome.payment().status()).isEqualTo(PaymentStatus.APPROVED);
        verify(paymentTransactionService).markApproved(10L, "payment-key", null);
        verify(paymentReservationFinalizer).finalizeApprovedPayment(10L);
        verify(paymentReservationFinalizer, never()).releaseConfirmFailed(any());
    }

    @DisplayName("Toss 승인 요청과 조회가 모두 불명확하면 CONFIRMING 상태를 유지해 복구 잡으로 넘긴다")
    @Test
    void confirm_gatewayFail_lookupFail_keepConfirming() {
        //given
        PaymentGatewayUncertainException gatewayException = new PaymentGatewayUncertainException(
                "Toss confirm result is uncertain.", new IllegalStateException("read timeout"));
        PaymentGatewayUncertainException lookupException = new PaymentGatewayUncertainException(
                "Toss lookup result is uncertain.", new IllegalStateException("read timeout"));
        Payment confirmingPayment = readyPayment(10L, 1L, 1L, "order-1", 10000L);
        confirmingPayment.confirming("payment-key");
        when(paymentTransactionService.startConfirm(1L, new PaymentConfirmRequest("payment-key", "order-1", 10000L)))
                .thenReturn(new PaymentConfirmOperation(
                        10L, 1L, 1L, "order-1", "payment-key", 10000L, confirmingPayment, true));
        doThrow(gatewayException).when(paymentGateway).confirm("payment-key", "order-1", 10000L);
        doThrow(lookupException).when(paymentGateway).getPayment("payment-key");

        //when
        PaymentConfirmOutcome outcome = paymentService.confirm(
                1L,
                new PaymentConfirmRequest("payment-key", "order-1", 10000L)
        );

        //then
        assertThat(outcome.reservationFinalized()).isFalse();
        assertThat(outcome.payment().status()).isEqualTo(PaymentStatus.CONFIRMING);
        assertThat(gatewayException.getSuppressed()).contains(lookupException);
        verify(paymentTransactionService).recordFailure(
                10L, PaymentFailureType.GATEWAY_UNCERTAIN, gatewayException);
        verify(paymentReservationFinalizer, never()).releaseConfirmFailed(any());
    }

    @DisplayName("예약 확정 실패 시 보상 취소 후 결제/예약/좌석을 마무리한다")
    @Test
    void confirm_fulfillmentFail_cancelAndFinalizeCompensation() {
        //given
        Payment approvedPayment = approvedPayment(10L, 1L, 1L, "order-1", 10000L, "payment-key");
        Payment cancelingPayment = approvedPayment(10L, 1L, 1L, "order-1", 10000L, "payment-key");
        cancelingPayment.canceling(PaymentCancellationType.FULFILLMENT_COMPENSATION);
        Payment canceledPayment = canceledPayment(10L, 1L, 1L, "order-1", 10000L, "payment-key");
        RuntimeException reservationException = new IllegalStateException("Reservation confirmation failed.");
        when(paymentTransactionService.startConfirm(1L, new PaymentConfirmRequest("payment-key", "order-1", 10000L)))
                .thenReturn(new PaymentConfirmOperation(10L, 1L, 1L, "order-1", "payment-key", 10000L));
        when(paymentGateway.confirm("payment-key", "order-1", 10000L))
                .thenReturn(new PaymentConfirmResult("payment-key", "order-1", 10000L));
        when(paymentTransactionService.markApproved(10L, "payment-key", null)).thenReturn(approvedPayment);
        doThrow(reservationException).when(paymentReservationFinalizer).finalizeApprovedPayment(10L);
        when(paymentTransactionService.markCanceling(10L, PaymentCancellationType.FULFILLMENT_COMPENSATION)).thenReturn(cancelingPayment);
        when(paymentGateway.cancel(eq("payment-key"), eq("Reservation confirmation failed."), any()))
                .thenReturn(new PaymentCancelResult("payment-key", "order-1", 10000L));
        when(paymentReservationFinalizer.finalizeFulfillmentCompensation(10L)).thenReturn(canceledPayment);

        //when then
        assertThatThrownBy(() -> paymentService.confirm(
                1L,
                new PaymentConfirmRequest("payment-key", "order-1", 10000L)
        ))
                .isSameAs(reservationException);

        verify(paymentTransactionService).markCanceling(10L, PaymentCancellationType.FULFILLMENT_COMPENSATION);
        verify(paymentTransactionService).recordFailure(10L, PaymentFailureType.FULFILLMENT_FAILED, reservationException);
        assertThat(meterRegistry.counter("payment.compensation", "trigger", "confirm").count()).isEqualTo(1);
        verify(paymentGateway).cancel(eq("payment-key"), eq("Reservation confirmation failed."), any());
        verify(paymentReservationFinalizer).finalizeFulfillmentCompensation(10L);
    }

    @DisplayName("보상 취소 timeout은 CANCEL_FAILED로 확정하지 않고 CANCELING 복구로 넘긴다")
    @Test
    void confirm_compensationTimeout_keepsCanceling() {
        Payment approvedPayment = approvedPayment(10L, 1L, 1L, "order-1", 10000L, "payment-key");
        Payment cancelingPayment = approvedPayment(10L, 1L, 1L, "order-1", 10000L, "payment-key");
        cancelingPayment.canceling(PaymentCancellationType.FULFILLMENT_COMPENSATION);
        RuntimeException fulfillmentException = new IllegalStateException("Reservation confirmation failed.");
        PaymentGatewayUncertainException timeout = new PaymentGatewayUncertainException(
                "Toss cancel result is uncertain.", new IllegalStateException("read timeout"));
        PaymentConfirmRequest request = new PaymentConfirmRequest("payment-key", "order-1", 10000L);
        when(paymentTransactionService.startConfirm(1L, request))
                .thenReturn(new PaymentConfirmOperation(10L, 1L, 1L, "order-1", "payment-key", 10000L));
        when(paymentGateway.confirm("payment-key", "order-1", 10000L))
                .thenReturn(new PaymentConfirmResult("payment-key", "order-1", 10000L));
        when(paymentTransactionService.markApproved(10L, "payment-key", null)).thenReturn(approvedPayment);
        doThrow(fulfillmentException).when(paymentReservationFinalizer).finalizeApprovedPayment(10L);
        when(paymentTransactionService.markCanceling(10L, PaymentCancellationType.FULFILLMENT_COMPENSATION)).thenReturn(cancelingPayment);
        doThrow(timeout).when(paymentGateway)
                .cancel(eq("payment-key"), eq("Reservation confirmation failed."), any());
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult(
                        "payment-key", "order-1", 10000L, PaymentGatewayStatus.UNKNOWN));

        assertThatThrownBy(() -> paymentService.confirm(1L, request))
                .isSameAs(fulfillmentException)
                .satisfies(exception -> assertThat(exception.getSuppressed()).contains(timeout));

        verify(paymentTransactionService).markCanceling(10L, PaymentCancellationType.FULFILLMENT_COMPENSATION);
        verify(paymentTransactionService, never()).markCancelFailed(10L);
        verify(paymentTransactionService).recordFailure(
                10L, PaymentFailureType.GATEWAY_UNCERTAIN, timeout);
        verify(paymentReservationFinalizer, never()).finalizeFulfillmentCompensation(any());
    }

    @DisplayName("예약 확정이 일시적 DB 오류로 실패하면 보상 취소하지 않고 APPROVED로 남겨 복구 잡에 넘긴다")
    @Test
    void confirm_fulfillmentTransientFail_keepApprovedForRecovery() {
        //given
        Payment approvedPayment = approvedPayment(10L, 1L, 1L, "order-1", 10000L, "payment-key");
        // 락 경합 등 일시적 DB 오류. 짧은 즉시 재시도가 소진돼도 이미 승인된 결제를 취소하면 안 된다.
        RuntimeException transientException = new CannotAcquireLockException("Lock wait timeout.");
        when(paymentTransactionService.startConfirm(1L, new PaymentConfirmRequest("payment-key", "order-1", 10000L)))
                .thenReturn(new PaymentConfirmOperation(10L, 1L, 1L, "order-1", "payment-key", 10000L));
        when(paymentGateway.confirm("payment-key", "order-1", 10000L))
                .thenReturn(new PaymentConfirmResult("payment-key", "order-1", 10000L));
        when(paymentTransactionService.markApproved(10L, "payment-key", null)).thenReturn(approvedPayment);
        doThrow(transientException).when(paymentReservationFinalizer).finalizeApprovedPayment(10L);

        //when
        PaymentConfirmOutcome outcome = paymentService.confirm(
                1L,
                new PaymentConfirmRequest("payment-key", "order-1", 10000L)
        );

        //then
        // 결제는 승인됐지만 예약 확정은 아직이다. 컨트롤러가 이 값으로 200/202를 가른다.
        assertThat(outcome.reservationFinalized()).isFalse();
        assertThat(outcome.payment().status()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(meterRegistry.counter("payment.confirm", "outcome", "pending_recovery").count()).isEqualTo(1);
        // 즉시 재시도 한도(3회)에서 마지막 시도 뒤에는 재시도하지 않으므로 2회 계측된다.
        assertThat(meterRegistry.counter("payment.finalize.retry").count()).isEqualTo(2);
        // 즉시 재시도 한도만큼 시도한 뒤 복구 잡에 넘긴다.
        verify(paymentReservationFinalizer, times(3)).finalizeApprovedPayment(10L);
        verify(paymentTransactionService).recordFailure(10L, PaymentFailureType.FULFILLMENT_FAILED, transientException);
        // 보상 취소 경로로 새지 않는다.
        verify(paymentTransactionService, never()).markCanceling(eq(10L), any());
        verify(paymentGateway, never()).cancel(any(), any(), any());
        verify(paymentReservationFinalizer, never()).finalizeFulfillmentCompensation(10L);
    }

    @DisplayName("예약 확정 실패 후 PG 취소가 성공했지만 로컬 마무리에 실패하면 CANCELING 복구로 넘긴다")
    @Test
    void confirm_fulfillmentFail_finalizeCompensationFail_keepCanceling() {
        //given
        Payment approvedPayment = approvedPayment(10L, 1L, 1L, "order-1", 10000L, "payment-key");
        Payment cancelingPayment = approvedPayment(10L, 1L, 1L, "order-1", 10000L, "payment-key");
        cancelingPayment.canceling(PaymentCancellationType.FULFILLMENT_COMPENSATION);
        RuntimeException reservationException = new IllegalStateException("Reservation confirmation failed.");
        RuntimeException finalizeException = new IllegalStateException("Schedule seat not found.");
        when(paymentTransactionService.startConfirm(1L, new PaymentConfirmRequest("payment-key", "order-1", 10000L)))
                .thenReturn(new PaymentConfirmOperation(10L, 1L, 1L, "order-1", "payment-key", 10000L));
        when(paymentGateway.confirm("payment-key", "order-1", 10000L))
                .thenReturn(new PaymentConfirmResult("payment-key", "order-1", 10000L));
        when(paymentTransactionService.markApproved(10L, "payment-key", null)).thenReturn(approvedPayment);
        doThrow(reservationException).when(paymentReservationFinalizer).finalizeApprovedPayment(10L);
        when(paymentTransactionService.markCanceling(10L, PaymentCancellationType.FULFILLMENT_COMPENSATION)).thenReturn(cancelingPayment);
        when(paymentGateway.cancel(eq("payment-key"), eq("Reservation confirmation failed."), any()))
                .thenReturn(new PaymentCancelResult("payment-key", "order-1", 10000L));
        doThrow(finalizeException).when(paymentReservationFinalizer).finalizeFulfillmentCompensation(10L);

        //when then
        assertThatThrownBy(() -> paymentService.confirm(
                1L,
                new PaymentConfirmRequest("payment-key", "order-1", 10000L)
        ))
                .isSameAs(reservationException)
                .satisfies(exception -> assertThat(exception.getSuppressed()).contains(finalizeException));

        verify(paymentTransactionService).markCanceling(10L, PaymentCancellationType.FULFILLMENT_COMPENSATION);
        verify(paymentGateway).cancel(eq("payment-key"), eq("Reservation confirmation failed."), any());
        verify(paymentReservationFinalizer).finalizeFulfillmentCompensation(10L);
        verify(paymentTransactionService, never()).markCancelFailed(10L);
        verify(paymentTransactionService, never()).recordFailure(10L, PaymentFailureType.CANCEL_FAILED, finalizeException);
    }

    @DisplayName("결제 완료 예약을 환불하면 PG 취소 후 결제/예약/좌석을 한 트랜잭션으로 마무리한다")
    @Test
    void refund_success() {
        //given
        Payment cancelingPayment = approvedPayment(10L, 1L, 1L, "order-1", 10000L, "payment-key");
        cancelingPayment.canceling(PaymentCancellationType.USER_REFUND);
        Payment canceledPayment = canceledPayment(10L, 1L, 1L, "order-1", 10000L, "payment-key");
        when(paymentTransactionService.startRefund(1L, 1L))
                .thenReturn(new PaymentRefundOperation(10L, "payment-key", cancelingPayment, true));
        when(paymentGateway.cancel(eq("payment-key"), eq("Customer requested refund."), any()))
                .thenReturn(new PaymentCancelResult("payment-key", "order-1", 10000L));
        when(paymentReservationFinalizer.finalizeRefund(10L)).thenReturn(canceledPayment);

        //when
        PaymentRefundOutcome outcome = paymentService.refund(1L, 1L);

        //then
        assertThat(outcome.refundFinalized()).isTrue();
        assertThat(outcome.payment().status()).isEqualTo(PaymentStatus.CANCELED);
        verify(paymentGateway).cancel(eq("payment-key"), eq("Customer requested refund."), any());
        verify(paymentReservationFinalizer).finalizeRefund(10L);
    }

    @DisplayName("CANCELING 환불 재요청은 PG 취소를 반복하지 않고 202용 처리 중 결과를 반환한다")
    @Test
    void refund_cancelingReentry_skipsGatewayCancel() {
        Payment cancelingPayment = approvedPayment(10L, 1L, 1L, "order-1", 10000L, "payment-key");
        cancelingPayment.canceling(PaymentCancellationType.USER_REFUND);
        when(paymentTransactionService.startRefund(1L, 1L))
                .thenReturn(new PaymentRefundOperation(10L, "payment-key", cancelingPayment, false));

        PaymentRefundOutcome outcome = paymentService.refund(1L, 1L);

        assertThat(outcome.refundFinalized()).isFalse();
        assertThat(outcome.payment().status()).isEqualTo(PaymentStatus.CANCELING);
        verify(paymentGateway, never()).cancel(any(), any(), any());
        verify(paymentReservationFinalizer, never()).finalizeRefund(any());
    }

    @DisplayName("완료된 환불 재요청은 PG 취소 없이 기존 CANCELED 결과를 반환한다")
    @Test
    void refund_canceledReentry_returnsExistingResult() {
        Payment canceledPayment = canceledPayment(10L, 1L, 1L, "order-1", 10000L, "payment-key");
        when(paymentTransactionService.startRefund(1L, 1L))
                .thenReturn(new PaymentRefundOperation(10L, "payment-key", canceledPayment, false));

        PaymentRefundOutcome outcome = paymentService.refund(1L, 1L);

        assertThat(outcome.refundFinalized()).isTrue();
        assertThat(outcome.payment().status()).isEqualTo(PaymentStatus.CANCELED);
        verify(paymentGateway, never()).cancel(any(), any(), any());
        verify(paymentReservationFinalizer, never()).finalizeRefund(any());
    }

    @DisplayName("결제 완료 상태가 아닌 예약은 환불 전에 실패하고 PG 취소를 호출하지 않는다")
    @Test
    void refund_notReserved_fail() {
        //given
        when(paymentTransactionService.startRefund(1L, 1L))
                .thenThrow(new BusinessException(ErrorCode.RESERVATION_NOT_REFUNDABLE));

        //when then
        assertThatThrownBy(() -> paymentService.refund(1L, 1L))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.RESERVATION_NOT_REFUNDABLE);

        verify(paymentGateway, never()).cancel(any(), any(), any());
        verify(paymentReservationFinalizer, never()).finalizeRefund(any());
    }

    @DisplayName("PG 취소가 실패하면 취소 실패 상태와 실패 이력을 남기고 예약은 환불 처리하지 않는다")
    @Test
    void refund_gatewayFail_cancelFailed() {
        //given
        Payment cancelingPayment = approvedPayment(10L, 1L, 1L, "order-1", 10000L, "payment-key");
        cancelingPayment.canceling(PaymentCancellationType.USER_REFUND);
        RuntimeException gatewayException = new IllegalStateException("Toss cancel failed.");
        when(paymentTransactionService.startRefund(1L, 1L))
                .thenReturn(new PaymentRefundOperation(10L, "payment-key", cancelingPayment, true));
        doThrow(gatewayException).when(paymentGateway)
                .cancel(eq("payment-key"), eq("Customer requested refund."), any());

        //when then
        assertThatThrownBy(() -> paymentService.refund(1L, 1L))
                .isSameAs(gatewayException);

        verify(paymentTransactionService).markCancelFailed(10L);
        verify(paymentTransactionService).recordFailure(10L, PaymentFailureType.CANCEL_FAILED, gatewayException);
        verify(paymentReservationFinalizer, never()).finalizeRefund(any());
    }

    @DisplayName("PG 취소 timeout은 결과 불명확 이력을 남기고 CANCELING 복구로 넘긴다")
    @Test
    void refund_gatewayTimeout_keepsCanceling() {
        Payment cancelingPayment = approvedPayment(10L, 1L, 1L, "order-1", 10000L, "payment-key");
        cancelingPayment.canceling(PaymentCancellationType.USER_REFUND);
        PaymentGatewayUncertainException timeout = new PaymentGatewayUncertainException(
                "Toss cancel result is uncertain.", new IllegalStateException("read timeout"));
        when(paymentTransactionService.startRefund(1L, 1L))
                .thenReturn(new PaymentRefundOperation(10L, "payment-key", cancelingPayment, true));
        doThrow(timeout).when(paymentGateway)
                .cancel(eq("payment-key"), eq("Customer requested refund."), any());
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult(
                        "payment-key", "order-1", 10000L, PaymentGatewayStatus.UNKNOWN));

        PaymentRefundOutcome outcome = paymentService.refund(1L, 1L);

        assertThat(outcome.refundFinalized()).isFalse();
        assertThat(outcome.payment().status()).isEqualTo(PaymentStatus.CANCELING);
        verify(paymentTransactionService, never()).markCancelFailed(10L);
        verify(paymentTransactionService).recordFailure(
                10L, PaymentFailureType.GATEWAY_UNCERTAIN, timeout);
        verify(paymentReservationFinalizer, never()).finalizeRefund(any());
    }

    @DisplayName("내 결제 목록을 최신순으로 조회한다")
    @Test
    void getMyPayments_success() {
        //given
        PageRequest pageable = PageRequest.of(0, 20);
        Payment payment = approvedPayment(10L, 1L, 1L, "order-1", 10000L, "payment-key");
        when(paymentRepository.findAllByMemberId(1L, pageable))
                .thenReturn(new PageImpl<>(List.of(payment), pageable, 1));

        //when
        var response = paymentQueryService.getMyPayments(1L, pageable);

        //then
        assertThat(response.content()).hasSize(1);
        assertThat(response.content().get(0).paymentId()).isEqualTo(10L);
        assertThat(response.content().get(0).status()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(response.totalElements()).isEqualTo(1);
    }

    @DisplayName("본인의 결제 상세를 조회한다")
    @Test
    void getPayment_success() {
        //given
        Payment payment = approvedPayment(10L, 1L, 1L, "order-1", 10000L, "payment-key");
        when(paymentRepository.findByIdAndMemberId(10L, 1L)).thenReturn(Optional.of(payment));

        //when
        PaymentResponse response = paymentQueryService.getPayment(1L, 10L);

        //then
        assertThat(response.paymentId()).isEqualTo(10L);
        assertThat(response.paymentKey()).isEqualTo("payment-key");
        assertThat(response.status()).isEqualTo(PaymentStatus.APPROVED);
    }

    @DisplayName("다른 회원의 결제는 조회할 수 없다")
    @Test
    void getPayment_notOwned_fail() {
        //given
        when(paymentRepository.findByIdAndMemberId(10L, 1L)).thenReturn(Optional.empty());

        //when then
        assertThatThrownBy(() -> paymentQueryService.getPayment(1L, 10L))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.PAYMENT_NOT_FOUND);
    }

    private Payment canceledPayment(Long id, Long memberId, Long reservationId, String orderId, Long amount, String paymentKey) {
        Payment payment = approvedPayment(id, memberId, reservationId, orderId, amount, paymentKey);
        payment.canceling(PaymentCancellationType.USER_REFUND);
        payment.cancel();
        return payment;
    }

    private Reservation holdReservation(Long id, Long memberId) {
        Reservation reservation = Reservation.hold(memberId, 1L, 1L);
        ReflectionTestUtils.setField(reservation, "id", id);
        ReflectionTestUtils.setField(reservation, "holdExpiredAt", LocalDateTime.now().plusMinutes(5));
        return reservation;
    }

    private Payment readyPayment(Long id, Long memberId, Long reservationId, String orderId, Long amount) {
        Payment payment = Payment.ready(memberId, reservationId, orderId, amount, PaymentProvider.TOSS);
        ReflectionTestUtils.setField(payment, "id", id);
        return payment;
    }

    private Payment approvedPayment(Long id, Long memberId, Long reservationId, String orderId, Long amount, String paymentKey) {
        return approvedPayment(id, memberId, reservationId, orderId, amount, paymentKey, null);
    }

    private Payment approvedPayment(
            Long id,
            Long memberId,
            Long reservationId,
            String orderId,
            Long amount,
            String paymentKey,
            PaymentMethodDetails methodDetails
    ) {
        Payment payment = readyPayment(id, memberId, reservationId, orderId, amount);
        payment.confirming(paymentKey);
        payment.approve(paymentKey, methodDetails);
        return payment;
    }

    private PaymentMethodDetails cardMethodDetails() {
        return new PaymentMethodDetails(
                "카드",
                "61",
                "31",
                "123456******7890",
                "신용",
                0,
                "https://dashboard.tosspayments.com/receipt",
                OffsetDateTime.parse("2026-07-11T10:00:00+09:00"),
                null
        );
    }
}
