package com.eventticketing.core.payment.recovery;

import com.eventticketing.core.payment.Payment;
import com.eventticketing.core.payment.PaymentMetrics;
import com.eventticketing.core.payment.PaymentCancellationType;
import com.eventticketing.core.payment.PaymentCancellationGatewayService;
import com.eventticketing.core.payment.PaymentProvider;
import com.eventticketing.core.payment.PaymentRecoveryClaimLostException;
import com.eventticketing.core.payment.PaymentRepository;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.core.payment.PaymentTransactionService;
import com.eventticketing.core.payment.failure.PaymentFailureRepository;
import com.eventticketing.core.payment.failure.PaymentFailureType;
import com.eventticketing.core.payment.gateway.PaymentCancelResult;
import com.eventticketing.core.payment.gateway.PaymentGateway;
import com.eventticketing.core.payment.gateway.PaymentGatewayStatus;
import com.eventticketing.core.payment.gateway.PaymentLookupResult;
import com.eventticketing.core.payment.gateway.PaymentGatewayUncertainException;
import com.eventticketing.core.payment.PaymentReservationFinalizer;
import com.eventticketing.core.reservation.ReservationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.dao.CannotAcquireLockException;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentRecoveryServiceTest {

    @Mock
    private PaymentRepository paymentRepository;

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
        lenient().when(paymentTransactionService.claimRecovery(any(), any(), anyString(), any(), any()))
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
        when(paymentTransactionService.claimRecovery(eq(10L), eq(PaymentStatus.CANCELING), anyString(), any(), any()))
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
    @DisplayName("후보는 일괄 claim하지 않고 각 건을 처리하기 직전에 claim한다")
    @Test
    void recoverStuckCancelations_claimsEachCandidateRightBeforeProcessing() {
        //given
        Payment first = cancelingPayment(10L, 1L, 1L, "payment-key-1", PaymentCancellationType.USER_REFUND);
        Payment second = cancelingPayment(20L, 2L, 2L, "payment-key-2", PaymentCancellationType.USER_REFUND);
        when(paymentRepository.findRecoverable(
                eq(PaymentStatus.CANCELING), any(LocalDateTime.class), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(first, second));
        when(paymentGateway.cancel(any(), eq("Payment cancellation recovery."), any()))
                .thenAnswer(invocation -> {
                    String paymentKey = invocation.getArgument(0);
                    return new PaymentCancelResult(paymentKey, paymentKey.replace("payment-key", "order"), 10000L);
                });

        //when
        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckCancelations(Duration.ZERO);

        //then
        assertThat(result.scanned()).isEqualTo(2);
        assertThat(result.recovered()).isEqualTo(2);
        InOrder inOrder = inOrder(paymentTransactionService, paymentGateway);
        inOrder.verify(paymentTransactionService).claimRecovery(eq(10L), eq(PaymentStatus.CANCELING), anyString(), any(), any());
        inOrder.verify(paymentGateway).cancel(eq("payment-key-1"), any(), any());
        // 두 번째 건의 claim은 첫 건 처리가 끝난 뒤에 이루어진다.
        inOrder.verify(paymentTransactionService).claimRecovery(eq(20L), eq(PaymentStatus.CANCELING), anyString(), any(), any());
        inOrder.verify(paymentGateway).cancel(eq("payment-key-2"), any(), any());
    }

    @DisplayName("실패 기록 시점에 claim을 잃은 건은 실패로 세지 않고 나머지 배치를 계속 처리한다")
    @Test
    void recoverStuckCancelations_claimLostOnBackoff_skipsAndContinues() {
        //given
        Payment first = cancelingPayment(10L, 1L, 1L, "payment-key-1", PaymentCancellationType.USER_REFUND);
        Payment second = cancelingPayment(20L, 2L, 2L, "payment-key-2", PaymentCancellationType.USER_REFUND);
        when(paymentRepository.findRecoverable(
                eq(PaymentStatus.CANCELING), any(LocalDateTime.class), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(first, second));
        when(paymentGateway.cancel(eq("payment-key-1"), eq("Payment cancellation recovery."), any()))
                .thenThrow(new IllegalStateException("PG unavailable."));
        when(paymentGateway.cancel(eq("payment-key-2"), eq("Payment cancellation recovery."), any()))
                .thenReturn(new PaymentCancelResult("payment-key-2", "order-2", 10000L));
        // lease 만료 뒤 다른 작업자가 claim을 가져가 첫 건의 백오프 기록이 거절된다.
        when(paymentTransactionService.scheduleRecoveryBackoff(eq(10L), anyString(), anyInt(), any(), any()))
                .thenThrow(new PaymentRecoveryClaimLostException("Payment recovery claim is not owned by this worker."));

        //when
        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckCancelations(Duration.ZERO);

        //then
        assertThat(result.scanned()).isEqualTo(2);
        assertThat(result.recovered()).isEqualTo(1);
        assertThat(result.failed()).isZero();
        assertThat(result.claimLost()).isEqualTo(1);
        verify(paymentReservationFinalizer).finalizeRefund(20L);
        verify(paymentTransactionService).registerRecoverySuccess(eq(20L), anyString());
        verify(paymentMetrics, never()).recoveryFailed(any());
    }

    @DisplayName("성공 기록 시점에 claim을 잃은 건은 실패로 기록하지 않는다")
    @Test
    void recoverStuckCancelations_claimLostOnSuccess_notRecordedAsFailure() {
        //given
        Payment cancelingPayment = cancelingPayment(10L, 1L, 1L, "payment-key", PaymentCancellationType.USER_REFUND);
        when(paymentRepository.findRecoverable(
                eq(PaymentStatus.CANCELING), any(LocalDateTime.class), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(cancelingPayment));
        when(paymentGateway.cancel(eq("payment-key"), eq("Payment cancellation recovery."), any()))
                .thenReturn(new PaymentCancelResult("payment-key", "order-1", 10000L));
        doThrow(new PaymentRecoveryClaimLostException("Payment recovery claim is not owned by this worker."))
                .when(paymentTransactionService).registerRecoverySuccess(eq(10L), anyString());

        //when
        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckCancelations(Duration.ZERO);

        //then
        assertThat(result.recovered()).isZero();
        assertThat(result.failed()).isZero();
        assertThat(result.claimLost()).isEqualTo(1);
        verify(paymentTransactionService, never()).scheduleRecoveryBackoff(any(), anyString(), anyInt(), any(), any());
        verify(paymentTransactionService, never()).recordFailure(any(), any(), any());
        verify(paymentMetrics, never()).recovered(any());
    }

    @DisplayName("CONFIRMING 복구 중 claim을 잃으면 복구 실패 이력을 남기지 않는다")
    @Test
    void recoverStuckConfirmings_claimLost_doesNotRecordRecoveryFailure() {
        //given
        Payment confirmingPayment = confirmingPayment(10L, 1L, 1L, "payment-key");
        when(paymentRepository.findRecoverable(
                eq(PaymentStatus.CONFIRMING), any(LocalDateTime.class), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(confirmingPayment));
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult("payment-key", "order-1", 10000L, PaymentGatewayStatus.DONE));
        doThrow(new PaymentRecoveryClaimLostException("Payment recovery claim is not owned by this worker."))
                .when(paymentTransactionService).registerRecoverySuccess(eq(10L), anyString());

        //when
        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckConfirmings(Duration.ZERO);

        //then
        assertThat(result.claimLost()).isEqualTo(1);
        assertThat(result.failed()).isZero();
        verify(paymentTransactionService, never()).recordFailure(eq(10L), eq(PaymentFailureType.RECOVERY_FAILED), any());
        verify(paymentTransactionService, never()).scheduleRecoveryBackoff(any(), anyString(), anyInt(), any(), any());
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
