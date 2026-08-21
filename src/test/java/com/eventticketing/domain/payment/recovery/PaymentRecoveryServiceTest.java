package com.eventticketing.domain.payment.recovery;

import com.eventticketing.domain.payment.Payment;
import com.eventticketing.domain.payment.PaymentMetrics;
import com.eventticketing.domain.payment.PaymentCancellationType;
import com.eventticketing.domain.payment.PaymentCancellationGatewayService;
import com.eventticketing.domain.payment.PaymentProvider;
import com.eventticketing.domain.payment.PaymentRepository;
import com.eventticketing.domain.payment.PaymentStatus;
import com.eventticketing.domain.payment.PaymentTransactionService;
import com.eventticketing.domain.payment.failure.PaymentFailureRepository;
import com.eventticketing.domain.payment.failure.PaymentFailureType;
import com.eventticketing.domain.payment.gateway.PaymentCancelResult;
import com.eventticketing.domain.payment.gateway.PaymentGateway;
import com.eventticketing.domain.payment.gateway.PaymentGatewayStatus;
import com.eventticketing.domain.payment.gateway.PaymentLookupResult;
import com.eventticketing.domain.payment.gateway.PaymentGatewayUncertainException;
import com.eventticketing.domain.payment.PaymentReservationFinalizer;
import com.eventticketing.domain.payment.failure.PaymentFailure;
import com.eventticketing.domain.reservation.Reservation;
import com.eventticketing.domain.reservation.ReservationRepository;
import com.eventticketing.domain.reservation.ReservationStatus;
import com.eventticketing.dto.payment.PaymentGatewayComparisonResponse;
import com.eventticketing.dto.payment.PaymentGatewayComparisonResponse.GatewayLookupOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.dao.CannotAcquireLockException;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentRecoveryServiceTest {

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private ReservationRepository reservationRepository;

    @Mock
    private PaymentGateway paymentGateway;

    private PaymentCancellationGatewayService paymentCancellationGatewayService;

    @Mock
    private PaymentReservationFinalizer paymentReservationFinalizer;

    @Mock
    private PaymentTransactionService paymentTransactionService;

    @Mock
    private PaymentFailureRepository paymentFailureRepository;

    @Mock
    private PaymentMetrics paymentMetrics;

    @InjectMocks
    private PaymentRecoveryService paymentRecoveryService;

    @BeforeEach
    void setUpCancellationGatewayService() {
        paymentCancellationGatewayService = new PaymentCancellationGatewayService(paymentGateway);
        ReflectionTestUtils.setField(
                paymentRecoveryService, "paymentCancellationGatewayService", paymentCancellationGatewayService);
        lenient().when(paymentTransactionService.claimRecovery(any(), any(), anyString(), any()))
                .thenReturn(true);
    }

    @DisplayName("CANCELING에 멈춘 결제는 멱등 재취소 후 결제/예약/좌석을 한 번에 마무리한다")
    @Test
    void recoverStuckCancelations_success() {
        //given
        Payment cancelingPayment = cancelingPayment(10L, 1L, 1L, "payment-key", PaymentCancellationType.USER_REFUND);
        when(paymentRepository.findRecoverable(
                eq(PaymentStatus.CANCELING), any(LocalDateTime.class), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(cancelingPayment));
        when(paymentGateway.cancel(eq("payment-key"), eq("Payment cancellation recovery."), any()))
                .thenReturn(new PaymentCancelResult("payment-key", "order-1", 10000L));

        //when
        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckCancelations(Duration.ZERO);

        //then
        assertThat(result.scanned()).isEqualTo(1);
        assertThat(result.recovered()).isEqualTo(1);
        assertThat(result.failed()).isZero();
        verify(paymentGateway).cancel(eq("payment-key"), eq("Payment cancellation recovery."), any());
        verify(paymentReservationFinalizer).finalizeRefund(10L);
    }

    @DisplayName("다른 작업자가 먼저 claim한 결제는 PG 취소와 로컬 후처리를 실행하지 않는다")
    @Test
    void recoverStuckCancelations_claimLost_skipsPayment() {
        Payment cancelingPayment = cancelingPayment(
                10L, 1L, 1L, "payment-key", PaymentCancellationType.USER_REFUND);
        when(paymentRepository.findRecoverable(
                eq(PaymentStatus.CANCELING), any(LocalDateTime.class), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(cancelingPayment));
        when(paymentTransactionService.claimRecovery(eq(10L), eq(PaymentStatus.CANCELING), anyString(), any()))
                .thenReturn(false);

        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckCancelations(Duration.ZERO);

        assertThat(result.scanned()).isZero();
        assertThat(result.recovered()).isZero();
        verify(paymentGateway, never()).cancel(any(), any(), any());
        verify(paymentReservationFinalizer, never()).finalizeRefund(any());
    }

    @DisplayName("과거 FULFILLMENT_FAILED 결제는 CANCELING으로 편입해 보상 취소를 마무리한다")
    @Test
    void recoverStuckFulfillmentFailures_success() {
        Payment failedPayment = approvedPayment(10L, 1L, 1L, "payment-key");
        failedPayment.fulfillmentFail();
        Payment cancelingPayment = cancelingPayment(
                10L, 1L, 1L, "payment-key", PaymentCancellationType.FULFILLMENT_COMPENSATION);
        when(paymentRepository.findRecoverable(
                eq(PaymentStatus.FULFILLMENT_FAILED), any(LocalDateTime.class), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(failedPayment));
        when(paymentTransactionService.markCanceling(
                10L, PaymentCancellationType.FULFILLMENT_COMPENSATION)).thenReturn(cancelingPayment);
        when(paymentGateway.cancel(eq("payment-key"), eq("Payment cancellation recovery."), any()))
                .thenReturn(new PaymentCancelResult("payment-key", "order-1", 10000L));

        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckFulfillmentFailures(Duration.ZERO);

        assertThat(result.recovered()).isEqualTo(1);
        assertThat(result.failed()).isZero();
        verify(paymentReservationFinalizer).finalizeFulfillmentCompensation(10L);
    }

    @DisplayName("CANCEL_FAILED 운영 재개는 트랜잭션에서 복원한 동일 취소 작업을 마무리한다")
    @Test
    void resumeCancelFailed_success() {
        Payment cancelingPayment = cancelingPayment(
                10L, 1L, 1L, "payment-key", PaymentCancellationType.USER_REFUND);
        when(paymentTransactionService.resumeCancelFailed(10L)).thenReturn(cancelingPayment);
        when(paymentGateway.cancel(eq("payment-key"), eq("Payment cancellation recovery."), any()))
                .thenReturn(new PaymentCancelResult("payment-key", "order-1", 10000L));

        PaymentRecoveryResult result = paymentRecoveryService.resumeCancelFailed(10L);

        assertThat(result.recovered()).isEqualTo(1);
        assertThat(result.failed()).isZero();
        verify(paymentReservationFinalizer).finalizeRefund(10L);
    }

    @DisplayName("PG 재취소가 실패하면 예약 마무리는 시도하지 않고 다음 실행으로 미룬다")
    @Test
    void recoverStuckCancelations_gatewayFail_skip() {
        //given
        RuntimeException gatewayException = new IllegalStateException("Toss cancel failed.");
        Payment cancelingPayment = cancelingPayment(10L, 1L, 1L, "payment-key", PaymentCancellationType.USER_REFUND);
        when(paymentRepository.findRecoverable(
                eq(PaymentStatus.CANCELING), any(LocalDateTime.class), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(cancelingPayment));
        doThrow(gatewayException)
                .when(paymentGateway).cancel(eq("payment-key"), eq("Payment cancellation recovery."), any());

        //when
        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckCancelations(Duration.ZERO);

        //then
        assertThat(result.scanned()).isEqualTo(1);
        assertThat(result.recovered()).isZero();
        assertThat(result.failed()).isEqualTo(1);
        verify(paymentReservationFinalizer, never()).finalizeRefund(any());
        verify(paymentReservationFinalizer, never()).finalizeFulfillmentCompensation(any());
        verify(paymentTransactionService).recordFailure(10L, PaymentFailureType.CANCEL_FAILED, gatewayException);
    }

    @DisplayName("PG 재취소 timeout은 확정 실패가 아닌 결과 불명확 이력으로 남긴다")
    @Test
    void recoverStuckCancelations_timeout_recordUncertain() {
        PaymentGatewayUncertainException timeout = new PaymentGatewayUncertainException(
                "Toss cancel result is uncertain.", new IllegalStateException("read timeout"));
        Payment cancelingPayment = cancelingPayment(
                10L, 1L, 1L, "payment-key", PaymentCancellationType.USER_REFUND);
        when(paymentRepository.findRecoverable(
                eq(PaymentStatus.CANCELING), any(LocalDateTime.class), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(cancelingPayment));
        doThrow(timeout).when(paymentGateway)
                .cancel(eq("payment-key"), eq("Payment cancellation recovery."), any());
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult(
                        "payment-key", "order-1", 10000L, PaymentGatewayStatus.UNKNOWN));

        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckCancelations(Duration.ZERO);

        assertThat(result.failed()).isEqualTo(1);
        verify(paymentTransactionService).recordFailure(
                10L, PaymentFailureType.GATEWAY_UNCERTAIN, timeout);
        verify(paymentTransactionService, never()).recordFailure(
                10L, PaymentFailureType.CANCEL_FAILED, timeout);
    }

    @DisplayName("보상 취소 목적의 CANCELING 결제는 보상 취소 마무리로 분기한다")
    @Test
    void recoverStuckCancelations_fulfillmentCompensation() {
        //given
        Payment cancelingPayment = cancelingPayment(
                10L,
                1L,
                1L,
                "payment-key",
                PaymentCancellationType.FULFILLMENT_COMPENSATION
        );
        when(paymentRepository.findRecoverable(
                eq(PaymentStatus.CANCELING), any(LocalDateTime.class), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(cancelingPayment));
        when(paymentGateway.cancel(eq("payment-key"), eq("Payment cancellation recovery."), any()))
                .thenReturn(new PaymentCancelResult("payment-key", "order-1", 10000L));

        //when
        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckCancelations(Duration.ZERO);

        //then
        assertThat(result.scanned()).isEqualTo(1);
        assertThat(result.recovered()).isEqualTo(1);
        assertThat(result.failed()).isZero();
        verify(paymentReservationFinalizer).finalizeFulfillmentCompensation(10L);
        verify(paymentReservationFinalizer, never()).finalizeRefund(any());
    }

    @DisplayName("한 건의 마무리 실패가 배치 전체를 중단시키지 않고 나머지를 계속 처리한다")
    @Test
    void recoverStuckCancelations_oneFails_othersContinue() {
        //given
        Payment first = cancelingPayment(10L, 1L, 1L, "payment-key-1", PaymentCancellationType.USER_REFUND);
        Payment second = cancelingPayment(20L, 2L, 2L, "payment-key-2", PaymentCancellationType.USER_REFUND);
        when(paymentRepository.findRecoverable(
                eq(PaymentStatus.CANCELING), any(LocalDateTime.class), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(first, second));
        when(paymentGateway.cancel(any(), eq("Payment cancellation recovery."), any()))
                .thenAnswer(invocation -> {
                    String paymentKey = invocation.getArgument(0);
                    String orderId = paymentKey.replace("payment-key", "order");
                    return new PaymentCancelResult(paymentKey, orderId, 10000L);
                });
        doThrow(new IllegalArgumentException("Schedule seat not found."))
                .when(paymentReservationFinalizer).finalizeRefund(10L);

        //when
        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckCancelations(Duration.ZERO);

        //then
        assertThat(result.scanned()).isEqualTo(2);
        assertThat(result.recovered()).isEqualTo(1);
        assertThat(result.failed()).isEqualTo(1);
        verify(paymentReservationFinalizer).finalizeRefund(20L);
        verify(paymentTransactionService).recordFailure(eq(10L), eq(PaymentFailureType.RECOVERY_FAILED), any(RuntimeException.class));
    }

    @DisplayName("CONFIRMING에 멈춘 결제가 PG 승인 완료면 APPROVED로 전환하고 예약을 확정한다")
    @Test
    void recoverStuckConfirmings_done_finalizeReservation() {
        //given
        Payment confirmingPayment = confirmingPayment(10L, 1L, 1L, "payment-key");
        when(paymentRepository.findRecoverable(
                eq(PaymentStatus.CONFIRMING), any(LocalDateTime.class), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(confirmingPayment));
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult("payment-key", "order-1", 10000L, PaymentGatewayStatus.DONE));

        //when
        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckConfirmings(Duration.ZERO);

        //then
        assertThat(result.scanned()).isEqualTo(1);
        assertThat(result.recovered()).isEqualTo(1);
        assertThat(result.failed()).isZero();
        verify(paymentTransactionService).markApproved(10L, "payment-key", null);
        verify(paymentReservationFinalizer).finalizeApprovedPayment(10L);
    }

    @DisplayName("CONFIRMING에 멈춘 결제가 PG에 없으면 승인 실패 처리하고 예약을 HOLD로 복원한다")
    @Test
    void recoverStuckConfirmings_notFound_releaseReservation() {
        //given
        Payment confirmingPayment = confirmingPayment(10L, 1L, 1L, "payment-key");
        when(paymentRepository.findRecoverable(
                eq(PaymentStatus.CONFIRMING), any(LocalDateTime.class), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(confirmingPayment));
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult("payment-key", null, null, PaymentGatewayStatus.NOT_FOUND));

        //when
        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckConfirmings(Duration.ZERO);

        //then
        assertThat(result.scanned()).isEqualTo(1);
        assertThat(result.recovered()).isEqualTo(1);
        assertThat(result.failed()).isZero();
        verify(paymentReservationFinalizer).releaseConfirmFailed(10L);
        verify(paymentTransactionService).recordFailure(eq(10L), eq(PaymentFailureType.CONFIRM_FAILED), any(Throwable.class));
    }

    @DisplayName("CONFIRMING 조회 자체가 실패하면 상태를 유지하고 다음 복구로 미룬다")
    @Test
    void recoverStuckConfirmings_lookupFail_retryLater() {
        //given
        Payment confirmingPayment = confirmingPayment(10L, 1L, 1L, "payment-key");
        when(paymentRepository.findRecoverable(
                eq(PaymentStatus.CONFIRMING), any(LocalDateTime.class), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(confirmingPayment));
        doThrow(new IllegalStateException("Toss lookup failed.")).when(paymentGateway).getPayment("payment-key");

        //when
        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckConfirmings(Duration.ZERO);

        //then
        assertThat(result.scanned()).isEqualTo(1);
        assertThat(result.recovered()).isZero();
        assertThat(result.failed()).isEqualTo(1);
        verify(paymentReservationFinalizer, never()).releaseConfirmFailed(any());
        verify(paymentTransactionService).recordFailure(eq(10L), eq(PaymentFailureType.RECOVERY_FAILED), any(RuntimeException.class));
    }

    @DisplayName("CONFIRMING PG 조회 timeout은 결과 불명확 이력으로 남기고 재시도한다")
    @Test
    void recoverStuckConfirmings_lookupTimeout_recordUncertain() {
        Payment confirmingPayment = confirmingPayment(10L, 1L, 1L, "payment-key");
        PaymentGatewayUncertainException timeout = new PaymentGatewayUncertainException(
                "Toss lookup result is uncertain.", new IllegalStateException("read timeout"));
        when(paymentRepository.findRecoverable(
                eq(PaymentStatus.CONFIRMING), any(LocalDateTime.class), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(confirmingPayment));
        doThrow(timeout).when(paymentGateway).getPayment("payment-key");

        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckConfirmings(Duration.ZERO);

        assertThat(result.failed()).isEqualTo(1);
        verify(paymentTransactionService).recordFailure(
                10L, PaymentFailureType.GATEWAY_UNCERTAIN, timeout);
        verify(paymentTransactionService, never()).recordFailure(
                10L, PaymentFailureType.RECOVERY_FAILED, timeout);
    }

    @DisplayName("CONFIRMING PG 조회가 UNKNOWN이면 결과 불명확 이력을 남기고 재시도한다")
    @Test
    void recoverStuckConfirmings_unknown_recordUncertain() {
        Payment confirmingPayment = confirmingPayment(10L, 1L, 1L, "payment-key");
        when(paymentRepository.findRecoverable(
                eq(PaymentStatus.CONFIRMING), any(LocalDateTime.class), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(confirmingPayment));
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult(
                        "payment-key", "order-1", 10000L, PaymentGatewayStatus.UNKNOWN));

        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckConfirmings(Duration.ZERO);

        assertThat(result.failed()).isEqualTo(1);
        verify(paymentTransactionService).recordFailure(
                eq(10L), eq(PaymentFailureType.GATEWAY_UNCERTAIN), any(PaymentGatewayUncertainException.class));
        verify(paymentTransactionService).scheduleRecoveryBackoff(
                eq(10L), anyString(), eq(5), any(Duration.class), any(Duration.class));
    }

    @DisplayName("APPROVED 예약 확정이 일시 장애로 실패하면 상태를 유지하고 실패 이력을 남긴다")
    @Test
    void recoverStuckApprovals_transientFail_recordFailure() {
        //given
        RuntimeException exception = new CannotAcquireLockException("Could not acquire lock.");
        Payment approvedPayment = approvedPayment(10L, 1L, 1L, "payment-key");
        when(paymentRepository.findRecoverableApproved(
                eq(ReservationStatus.PAYMENT_PENDING), any(LocalDateTime.class), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(approvedPayment));
        doThrow(exception).when(paymentReservationFinalizer).finalizeApprovedPayment(10L);

        //when
        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckApprovals(Duration.ZERO);

        //then
        assertThat(result.scanned()).isEqualTo(1);
        assertThat(result.recovered()).isZero();
        assertThat(result.failed()).isEqualTo(1);
        verify(paymentTransactionService).recordFailure(10L, PaymentFailureType.RECOVERY_FAILED, exception);
        verify(paymentGateway, never()).cancel(any(), any(), any());
    }

    @DisplayName("APPROVED에 멈춘 결제는 예약 확정을 재시도한다")
    @Test
    void recoverStuckApprovals_finalizeReservation() {
        //given
        Payment approvedPayment = approvedPayment(10L, 1L, 1L, "payment-key");
        when(paymentRepository.findRecoverableApproved(
                eq(ReservationStatus.PAYMENT_PENDING), any(LocalDateTime.class), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(approvedPayment));

        //when
        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckApprovals(Duration.ZERO);

        //then
        assertThat(result.scanned()).isEqualTo(1);
        assertThat(result.recovered()).isEqualTo(1);
        assertThat(result.failed()).isZero();
        verify(paymentReservationFinalizer).finalizeApprovedPayment(10L);
        verify(paymentGateway, never()).cancel(any(), any(), any());
    }

    @DisplayName("APPROVED 예약 확정이 불가능하면 보상 취소로 전환한다")
    @Test
    void recoverStuckApprovals_compensate() {
        //given
        RuntimeException finalizeException = new IllegalStateException("Reservation hold has expired.");
        Payment approvedPayment = approvedPayment(10L, 1L, 1L, "payment-key");
        Payment cancelingPayment = approvedPayment(10L, 1L, 1L, "payment-key");
        cancelingPayment.canceling(PaymentCancellationType.FULFILLMENT_COMPENSATION);
        when(paymentRepository.findRecoverableApproved(
                eq(ReservationStatus.PAYMENT_PENDING), any(LocalDateTime.class), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(approvedPayment));
        doThrow(finalizeException).when(paymentReservationFinalizer).finalizeApprovedPayment(10L);
        when(paymentTransactionService.markFulfillmentFailedAndCanceling(10L)).thenReturn(cancelingPayment);
        when(paymentGateway.cancel(eq("payment-key"), eq("Approved payment recovery compensation."), any()))
                .thenReturn(new PaymentCancelResult("payment-key", "order-1", 10000L));

        //when
        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckApprovals(Duration.ZERO);

        //then
        assertThat(result.scanned()).isEqualTo(1);
        assertThat(result.recovered()).isEqualTo(1);
        assertThat(result.failed()).isZero();
        verify(paymentTransactionService).markFulfillmentFailedAndCanceling(10L);
        verify(paymentTransactionService).recordFailure(10L, PaymentFailureType.FULFILLMENT_FAILED, finalizeException);
        verify(paymentGateway).cancel(eq("payment-key"), eq("Approved payment recovery compensation."), any());
        verify(paymentReservationFinalizer).finalizeFulfillmentCompensation(10L);
    }

    @DisplayName("APPROVED 보상 취소의 PG 취소가 실패하면 실패 상태와 이력을 남긴다")
    @Test
    void recoverStuckApprovals_compensationCancelFail() {
        //given
        RuntimeException finalizeException = new IllegalStateException("Reservation hold has expired.");
        RuntimeException gatewayException = new IllegalStateException("Toss cancel failed.");
        Payment approvedPayment = approvedPayment(10L, 1L, 1L, "payment-key");
        Payment cancelingPayment = approvedPayment(10L, 1L, 1L, "payment-key");
        cancelingPayment.canceling(PaymentCancellationType.FULFILLMENT_COMPENSATION);
        when(paymentRepository.findRecoverableApproved(
                eq(ReservationStatus.PAYMENT_PENDING), any(LocalDateTime.class), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(approvedPayment));
        doThrow(finalizeException).when(paymentReservationFinalizer).finalizeApprovedPayment(10L);
        when(paymentTransactionService.markFulfillmentFailedAndCanceling(10L)).thenReturn(cancelingPayment);
        doThrow(gatewayException).when(paymentGateway)
                .cancel(eq("payment-key"), eq("Approved payment recovery compensation."), any());

        //when
        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckApprovals(Duration.ZERO);

        //then
        assertThat(result.scanned()).isEqualTo(1);
        assertThat(result.recovered()).isZero();
        assertThat(result.failed()).isEqualTo(1);
        verify(paymentTransactionService).markCancelFailed(10L);
        verify(paymentTransactionService).recordFailure(10L, PaymentFailureType.CANCEL_FAILED, gatewayException);
        verify(paymentReservationFinalizer, never()).finalizeFulfillmentCompensation(any());
    }

    @DisplayName("수동 검토 결제의 로컬 상태와 PG 조회 결과를 대조하고 어떤 상태도 바꾸지 않는다")
    @Test
    void compareWithGateway_found_allMatches() {
        Payment payment = manualReviewPayment(10L, 1L, 1L, "payment-key");
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));
        when(reservationRepository.findById(1L)).thenReturn(Optional.of(paymentPendingReservation()));
        when(paymentFailureRepository.findTop10ByPaymentIdAndResolvedFalseOrderByCreatedAtDesc(10L))
                .thenReturn(List.of(PaymentFailure.unresolved(
                        10L, PaymentFailureType.RECOVERY_FAILED, new IllegalStateException("boom"))));
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult("payment-key", "order-1", 10000L, PaymentGatewayStatus.DONE));

        PaymentGatewayComparisonResponse response = paymentRecoveryService.compareWithGateway(10L);

        assertThat(response.lookupOutcome()).isEqualTo(GatewayLookupOutcome.FOUND);
        assertThat(response.reservationStatus()).isEqualTo(ReservationStatus.PAYMENT_PENDING);
        assertThat(response.unresolvedFailures()).hasSize(1);
        assertThat(response.gateway().status()).isEqualTo(PaymentGatewayStatus.DONE);
        assertThat(response.comparison().paymentKeyMatches()).isTrue();
        assertThat(response.comparison().orderIdMatches()).isTrue();
        assertThat(response.comparison().amountMatches()).isTrue();
        // 조회 전용 보장: 결제 상태·수동 검토 플래그가 그대로이고 전이/기록 트랜잭션이 호출되지 않는다.
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(payment.isManualReviewRequired()).isTrue();
        verifyNoInteractions(paymentTransactionService);
    }

    @DisplayName("PG 응답 금액이 로컬과 다르면 불일치로 표시한다")
    @Test
    void compareWithGateway_amountMismatch() {
        Payment payment = manualReviewPayment(10L, 1L, 1L, "payment-key");
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));
        when(reservationRepository.findById(1L)).thenReturn(Optional.of(paymentPendingReservation()));
        when(paymentFailureRepository.findTop10ByPaymentIdAndResolvedFalseOrderByCreatedAtDesc(10L))
                .thenReturn(List.of());
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult("payment-key", "order-1", 9000L, PaymentGatewayStatus.DONE));

        PaymentGatewayComparisonResponse response = paymentRecoveryService.compareWithGateway(10L);

        assertThat(response.lookupOutcome()).isEqualTo(GatewayLookupOutcome.FOUND);
        assertThat(response.comparison().amountMatches()).isFalse();
        assertThat(response.comparison().paymentKeyMatches()).isTrue();
    }

    @DisplayName("PG에 결제가 없으면 NOT_FOUND로 응답하고 비교는 만들지 않는다")
    @Test
    void compareWithGateway_notFound() {
        Payment payment = manualReviewPayment(10L, 1L, 1L, "payment-key");
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));
        when(reservationRepository.findById(1L)).thenReturn(Optional.of(paymentPendingReservation()));
        when(paymentFailureRepository.findTop10ByPaymentIdAndResolvedFalseOrderByCreatedAtDesc(10L))
                .thenReturn(List.of());
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult("payment-key", null, null, PaymentGatewayStatus.NOT_FOUND));

        PaymentGatewayComparisonResponse response = paymentRecoveryService.compareWithGateway(10L);

        assertThat(response.lookupOutcome()).isEqualTo(GatewayLookupOutcome.NOT_FOUND);
        assertThat(response.gateway().status()).isEqualTo(PaymentGatewayStatus.NOT_FOUND);
        assertThat(response.comparison()).isNull();
    }

    @DisplayName("PG 조회가 timeout 등으로 실패해도 로컬 상태는 응답하고 실패 이력을 남기지 않는다")
    @Test
    void compareWithGateway_lookupUncertain() {
        Payment payment = manualReviewPayment(10L, 1L, 1L, "payment-key");
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));
        when(reservationRepository.findById(1L)).thenReturn(Optional.of(paymentPendingReservation()));
        when(paymentFailureRepository.findTop10ByPaymentIdAndResolvedFalseOrderByCreatedAtDesc(10L))
                .thenReturn(List.of());
        when(paymentGateway.getPayment("payment-key"))
                .thenThrow(new PaymentGatewayUncertainException("Toss payment lookup result is uncertain.", null));

        PaymentGatewayComparisonResponse response = paymentRecoveryService.compareWithGateway(10L);

        assertThat(response.lookupOutcome()).isEqualTo(GatewayLookupOutcome.LOOKUP_UNCERTAIN);
        assertThat(response.gateway()).isNull();
        assertThat(response.payment().paymentId()).isEqualTo(10L);
        verifyNoInteractions(paymentTransactionService);
    }

    @DisplayName("paymentKey가 없으면 PG를 호출하지 않고 조회 불가로 응답한다")
    @Test
    void compareWithGateway_paymentKeyMissing() {
        Payment payment = Payment.ready(1L, 1L, "order-1", 10000L, PaymentProvider.TOSS);
        ReflectionTestUtils.setField(payment, "id", 10L);
        ReflectionTestUtils.setField(payment, "manualReviewRequired", true);
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));
        when(reservationRepository.findById(1L)).thenReturn(Optional.empty());
        when(paymentFailureRepository.findTop10ByPaymentIdAndResolvedFalseOrderByCreatedAtDesc(10L))
                .thenReturn(List.of());

        PaymentGatewayComparisonResponse response = paymentRecoveryService.compareWithGateway(10L);

        assertThat(response.lookupOutcome()).isEqualTo(GatewayLookupOutcome.PAYMENT_KEY_MISSING);
        assertThat(response.gateway()).isNull();
        verify(paymentGateway, never()).getPayment(any());
    }

    @DisplayName("CANCEL_FAILED 결제는 수동 검토 플래그 없이도 PG 대조를 허용한다")
    @Test
    void compareWithGateway_cancelFailed_allowed() {
        Payment payment = cancelingPayment(10L, 1L, 1L, "payment-key", PaymentCancellationType.USER_REFUND);
        payment.cancelFail();
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));
        when(reservationRepository.findById(1L)).thenReturn(Optional.of(paymentPendingReservation()));
        when(paymentFailureRepository.findTop10ByPaymentIdAndResolvedFalseOrderByCreatedAtDesc(10L))
                .thenReturn(List.of());
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult("payment-key", "order-1", 10000L, PaymentGatewayStatus.CANCELED));

        PaymentGatewayComparisonResponse response = paymentRecoveryService.compareWithGateway(10L);

        assertThat(response.lookupOutcome()).isEqualTo(GatewayLookupOutcome.FOUND);
        assertThat(response.gateway().status()).isEqualTo(PaymentGatewayStatus.CANCELED);
    }

    @DisplayName("수동 검토 대상이 아닌 결제는 PG 대조를 거부한다")
    @Test
    void compareWithGateway_normalPayment_rejected() {
        Payment payment = approvedPayment(10L, 1L, 1L, "payment-key");
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));

        assertThatThrownBy(() -> paymentRecoveryService.compareWithGateway(10L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Only manual review required or CANCEL_FAILED payment can be compared with gateway.");
        verify(paymentGateway, never()).getPayment(any());
    }

    @DisplayName("존재하지 않는 결제는 PG 대조를 요청할 수 없다")
    @Test
    void compareWithGateway_paymentNotFound() {
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> paymentRecoveryService.compareWithGateway(10L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Payment not found.");
    }

    private Payment manualReviewPayment(Long id, Long memberId, Long reservationId, String paymentKey) {
        Payment payment = approvedPayment(id, memberId, reservationId, paymentKey);
        ReflectionTestUtils.setField(payment, "manualReviewRequired", true);
        return payment;
    }

    private Reservation paymentPendingReservation() {
        Reservation reservation = Reservation.hold(1L, 1L, 1L);
        reservation.paymentPending();
        return reservation;
    }

    private Payment confirmingPayment(Long id, Long memberId, Long reservationId, String paymentKey) {
        Payment payment = Payment.ready(memberId, reservationId, "order-" + reservationId, 10000L, PaymentProvider.TOSS);
        ReflectionTestUtils.setField(payment, "id", id);
        payment.confirming(paymentKey);
        return payment;
    }

    private Payment cancelingPayment(
            Long id,
            Long memberId,
            Long reservationId,
            String paymentKey,
            PaymentCancellationType cancellationType
    ) {
        Payment payment = Payment.ready(memberId, reservationId, "order-" + reservationId, 10000L, PaymentProvider.TOSS);
        ReflectionTestUtils.setField(payment, "id", id);
        payment.confirming(paymentKey);
        payment.approve(paymentKey);
        payment.canceling(cancellationType);
        return payment;
    }

    private Payment approvedPayment(Long id, Long memberId, Long reservationId, String paymentKey) {
        Payment payment = Payment.ready(memberId, reservationId, "order-" + reservationId, 10000L, PaymentProvider.TOSS);
        ReflectionTestUtils.setField(payment, "id", id);
        payment.confirming(paymentKey);
        payment.approve(paymentKey);
        return payment;
    }
}
