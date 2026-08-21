package com.eventticketing.admin.service;

import com.eventticketing.admin.dto.payment.PaymentManualActionResponse;
import com.eventticketing.admin.dto.payment.PaymentManualActionResponse.ManualActionOutcome;
import com.eventticketing.core.payment.Payment;
import com.eventticketing.core.payment.PaymentCancellationGatewayService;
import com.eventticketing.core.payment.PaymentCancellationType;
import com.eventticketing.core.payment.PaymentMetrics;
import com.eventticketing.core.payment.PaymentProvider;
import com.eventticketing.core.payment.PaymentRepository;
import com.eventticketing.core.payment.PaymentReservationFinalizer;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.core.payment.PaymentTransactionService;
import com.eventticketing.core.payment.failure.PaymentFailureType;
import com.eventticketing.core.payment.gateway.PaymentCancelResult;
import com.eventticketing.core.payment.gateway.PaymentGateway;
import com.eventticketing.core.payment.gateway.PaymentGatewayStatus;
import com.eventticketing.core.payment.gateway.PaymentGatewayUncertainException;
import com.eventticketing.core.payment.gateway.PaymentLookupResult;
import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.core.reservation.ReservationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentManualActionServiceTest {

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
    private PaymentMetrics paymentMetrics;

    @InjectMocks
    private PaymentManualActionService paymentManualActionService;

    @BeforeEach
    void setUpCancellationGatewayService() {
        paymentCancellationGatewayService = new PaymentCancellationGatewayService(paymentGateway);
        ReflectionTestUtils.setField(
                paymentManualActionService,
                "paymentCancellationGatewayService",
                paymentCancellationGatewayService);
        lenient().when(reservationRepository.findById(1L))
                .thenReturn(Optional.of(paymentPendingReservation()));
    }

    // ---------------------------------------------------------------- sync-confirming

    @DisplayName("PG 승인 완료된 CONFIRMING 수동 검토 결제는 승인·예약 확정까지 종결한다")
    @Test
    void syncConfirming_gatewayDone_completes() {
        Payment payment = manualReview(confirmingPayment(10L, "payment-key"));
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult("payment-key", "order-1", 10000L, PaymentGatewayStatus.DONE));

        PaymentManualActionResponse response = paymentManualActionService.syncConfirming(10L);

        assertThat(response.outcome()).isEqualTo(ManualActionOutcome.COMPLETED);
        assertThat(response.beforePaymentStatus()).isEqualTo(PaymentStatus.CONFIRMING);
        assertThat(response.afterPaymentStatus()).isEqualTo(PaymentStatus.APPROVED);
        verify(paymentTransactionService).markApproved(eq(10L), eq("payment-key"), any());
        verify(paymentReservationFinalizer).finalizeApprovedPayment(10L);
        verify(paymentTransactionService).registerRecoverySuccess(10L);
        verify(paymentMetrics).recovered(PaymentStatus.CONFIRMING);
    }

    @DisplayName("PG 승인 반영 후 예약 확정이 실패하면 승인 상태를 유지하고 실패 이력만 남긴다")
    @Test
    void syncConfirming_finalizeFails_keepsApproved() {
        Payment payment = manualReview(confirmingPayment(10L, "payment-key"));
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult("payment-key", "order-1", 10000L, PaymentGatewayStatus.DONE));
        doThrow(new CannotAcquireLockException("lock timeout"))
                .when(paymentReservationFinalizer).finalizeApprovedPayment(10L);

        PaymentManualActionResponse response = paymentManualActionService.syncConfirming(10L);

        assertThat(response.outcome()).isEqualTo(ManualActionOutcome.FINALIZE_FAILED);
        assertThat(response.afterPaymentStatus()).isEqualTo(PaymentStatus.APPROVED);
        verify(paymentTransactionService)
                .recordFailure(eq(10L), eq(PaymentFailureType.RECOVERY_FAILED), any(RuntimeException.class));
        verify(paymentTransactionService, never()).registerRecoverySuccess(any());
    }

    @DisplayName("PG에 승인이 없는 CONFIRMING 수동 검토 결제는 승인 실패 처리하고 예약을 복원한다")
    @Test
    void syncConfirming_gatewayNotFound_releasesConfirmFailed() {
        Payment payment = manualReview(confirmingPayment(10L, "payment-key"));
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult("payment-key", null, null, PaymentGatewayStatus.NOT_FOUND));

        PaymentManualActionResponse response = paymentManualActionService.syncConfirming(10L);

        assertThat(response.outcome()).isEqualTo(ManualActionOutcome.COMPLETED);
        assertThat(response.afterPaymentStatus()).isEqualTo(PaymentStatus.CONFIRM_FAILED);
        verify(paymentReservationFinalizer).releaseConfirmFailed(10L);
        verify(paymentTransactionService)
                .recordFailure(eq(10L), eq(PaymentFailureType.CONFIRM_FAILED), any(Throwable.class));
        verify(paymentTransactionService).registerRecoverySuccess(10L);
    }

    @DisplayName("PG 조회가 불명확하면 어떤 상태도 바꾸지 않고 불명확으로 응답한다")
    @Test
    void syncConfirming_lookupUncertain_changesNothing() {
        Payment payment = manualReview(confirmingPayment(10L, "payment-key"));
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));
        when(paymentGateway.getPayment("payment-key"))
                .thenThrow(new PaymentGatewayUncertainException("uncertain", null));

        PaymentManualActionResponse response = paymentManualActionService.syncConfirming(10L);

        assertThat(response.outcome()).isEqualTo(ManualActionOutcome.PG_UNCERTAIN);
        assertThat(response.afterPaymentStatus()).isEqualTo(PaymentStatus.CONFIRMING);
        verify(paymentTransactionService, never()).markApproved(any(), any(), any());
        verify(paymentReservationFinalizer, never()).releaseConfirmFailed(any());
        verify(paymentTransactionService, never()).recordFailure(any(), any(), any());
        verify(paymentTransactionService, never()).registerRecoverySuccess(any());
    }

    @DisplayName("PG 조회 결과의 금액이 로컬과 다르면 자동 승인하지 않고 거절한다")
    @Test
    void syncConfirming_lookupMismatch_rejects() {
        Payment payment = manualReview(confirmingPayment(10L, "payment-key"));
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult("payment-key", "order-1", 99999L, PaymentGatewayStatus.DONE));

        assertThatThrownBy(() -> paymentManualActionService.syncConfirming(10L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Payment lookup result does not match.");
        verify(paymentTransactionService, never()).markApproved(any(), any(), any());
    }

    @DisplayName("수동 검토 상태가 아닌 CONFIRMING 결제는 동기화를 거절한다")
    @Test
    void syncConfirming_notManualReview_rejects() {
        Payment payment = confirmingPayment(10L, "payment-key");
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));

        assertThatThrownBy(() -> paymentManualActionService.syncConfirming(10L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Only manual review required CONFIRMING payment can be synced with gateway.");
    }

    // ---------------------------------------------------------------- retry-finalize

    @DisplayName("APPROVED 수동 검토 결제의 예약 확정 재시도에 성공하면 수동 검토를 종결한다")
    @Test
    void retryFinalize_success() {
        Payment payment = manualReview(approvedPayment(10L, "payment-key"));
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));

        PaymentManualActionResponse response = paymentManualActionService.retryFinalize(10L);

        assertThat(response.outcome()).isEqualTo(ManualActionOutcome.COMPLETED);
        verify(paymentReservationFinalizer).finalizeApprovedPayment(10L);
        verify(paymentTransactionService).registerRecoverySuccess(10L);
        verify(paymentMetrics).recovered(PaymentStatus.APPROVED);
    }

    @DisplayName("예약 확정 재시도가 실패하면 백오프 없이 실패 이력만 남기고 수동 검토를 유지한다")
    @Test
    void retryFinalize_failure_keepsManualReview() {
        Payment payment = manualReview(approvedPayment(10L, "payment-key"));
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));
        doThrow(new IllegalStateException("Seat is not available."))
                .when(paymentReservationFinalizer).finalizeApprovedPayment(10L);

        PaymentManualActionResponse response = paymentManualActionService.retryFinalize(10L);

        assertThat(response.outcome()).isEqualTo(ManualActionOutcome.FINALIZE_FAILED);
        assertThat(payment.isManualReviewRequired()).isTrue();
        verify(paymentTransactionService)
                .recordFailure(eq(10L), eq(PaymentFailureType.RECOVERY_FAILED), any(RuntimeException.class));
        verify(paymentTransactionService, never()).registerRecoverySuccess(any());
        verify(paymentTransactionService, never()).scheduleRecoveryBackoff(any(), org.mockito.ArgumentMatchers.anyInt(), any(), any());
    }

    @DisplayName("예약이 결제 대기 상태가 아니면 확정 재시도를 거절한다")
    @Test
    void retryFinalize_reservationNotPending_rejects() {
        Payment payment = manualReview(approvedPayment(10L, "payment-key"));
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));
        Reservation reserved = paymentPendingReservation();
        reserved.confirmPaid();
        when(reservationRepository.findById(1L)).thenReturn(Optional.of(reserved));

        assertThatThrownBy(() -> paymentManualActionService.retryFinalize(10L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Approved payment reservation is not payment pending.");
        verify(paymentReservationFinalizer, never()).finalizeApprovedPayment(any());
    }

    // ---------------------------------------------------------------- manual-refund

    @DisplayName("APPROVED 수동 검토 결제를 고정 멱등키 보상 취소로 수동 환불한다")
    @Test
    void manualRefund_success() {
        Payment payment = manualReview(approvedPayment(10L, "payment-key"));
        Payment cancelingPayment = manualReview(compensatingPayment(10L, "payment-key"));
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));
        when(paymentTransactionService.markCanceling(10L, PaymentCancellationType.FULFILLMENT_COMPENSATION))
                .thenReturn(cancelingPayment);
        when(paymentGateway.cancel(eq("payment-key"), eq("Manual refund by operator."), any()))
                .thenReturn(new PaymentCancelResult("payment-key", "order-1", 10000L));

        PaymentManualActionResponse response = paymentManualActionService.manualRefund(10L);

        assertThat(response.outcome()).isEqualTo(ManualActionOutcome.COMPLETED);
        assertThat(response.afterPaymentStatus()).isEqualTo(PaymentStatus.CANCELED);
        verify(paymentReservationFinalizer).finalizeFulfillmentCompensation(10L);
        verify(paymentTransactionService).registerRecoverySuccess(10L);
        verify(paymentMetrics).compensated("manual");
    }

    @DisplayName("PG 취소가 실패하면 CANCEL_FAILED로 남기고 resume-cancel 흐름에 넘긴다")
    @Test
    void manualRefund_gatewayCancelFails_marksCancelFailed() {
        Payment payment = manualReview(approvedPayment(10L, "payment-key"));
        Payment cancelingPayment = manualReview(compensatingPayment(10L, "payment-key"));
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));
        when(paymentTransactionService.markCanceling(10L, PaymentCancellationType.FULFILLMENT_COMPENSATION))
                .thenReturn(cancelingPayment);
        doThrow(new IllegalStateException("Toss cancel failed."))
                .when(paymentGateway).cancel(any(), any(), any());

        PaymentManualActionResponse response = paymentManualActionService.manualRefund(10L);

        assertThat(response.outcome()).isEqualTo(ManualActionOutcome.CANCEL_FAILED);
        assertThat(response.afterPaymentStatus()).isEqualTo(PaymentStatus.CANCEL_FAILED);
        verify(paymentTransactionService).markCancelFailed(10L);
        verify(paymentTransactionService)
                .recordFailure(eq(10L), eq(PaymentFailureType.CANCEL_FAILED), any(RuntimeException.class));
        verify(paymentReservationFinalizer, never()).finalizeFulfillmentCompensation(any());
    }

    @DisplayName("PG 취소 후 로컬 마무리가 실패하면 CANCELING을 유지해 재실행할 수 있다")
    @Test
    void manualRefund_finalizeFails_keepsCanceling() {
        Payment payment = manualReview(approvedPayment(10L, "payment-key"));
        Payment cancelingPayment = manualReview(compensatingPayment(10L, "payment-key"));
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));
        when(paymentTransactionService.markCanceling(10L, PaymentCancellationType.FULFILLMENT_COMPENSATION))
                .thenReturn(cancelingPayment);
        when(paymentGateway.cancel(eq("payment-key"), eq("Manual refund by operator."), any()))
                .thenReturn(new PaymentCancelResult("payment-key", "order-1", 10000L));
        doThrow(new CannotAcquireLockException("lock timeout"))
                .when(paymentReservationFinalizer).finalizeFulfillmentCompensation(10L);

        PaymentManualActionResponse response = paymentManualActionService.manualRefund(10L);

        assertThat(response.outcome()).isEqualTo(ManualActionOutcome.FINALIZE_FAILED);
        assertThat(response.afterPaymentStatus()).isEqualTo(PaymentStatus.CANCELING);
        verify(paymentTransactionService, never()).registerRecoverySuccess(any());
    }

    @DisplayName("보상 취소 진행 중(CANCELING) 결제의 수동 환불 재실행은 취소 전이 없이 이어서 마무리한다")
    @Test
    void manualRefund_alreadyCanceling_resumes() {
        Payment payment = manualReview(compensatingPayment(10L, "payment-key"));
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));
        when(paymentGateway.cancel(eq("payment-key"), eq("Manual refund by operator."), any()))
                .thenReturn(new PaymentCancelResult("payment-key", "order-1", 10000L));

        PaymentManualActionResponse response = paymentManualActionService.manualRefund(10L);

        assertThat(response.outcome()).isEqualTo(ManualActionOutcome.COMPLETED);
        verify(paymentTransactionService, never()).markCanceling(any(), any());
        verify(paymentReservationFinalizer).finalizeFulfillmentCompensation(10L);
    }

    @DisplayName("이미 보상 취소로 완료된 결제의 수동 환불 재요청은 기존 결과로 멱등 응답한다")
    @Test
    void manualRefund_alreadyCanceled_idempotent() {
        Payment payment = compensatingPayment(10L, "payment-key");
        payment.cancel();
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));

        PaymentManualActionResponse response = paymentManualActionService.manualRefund(10L);

        assertThat(response.outcome()).isEqualTo(ManualActionOutcome.COMPLETED);
        assertThat(response.afterPaymentStatus()).isEqualTo(PaymentStatus.CANCELED);
        verify(paymentGateway, never()).cancel(any(), any(), any());
        verify(paymentTransactionService, never()).markCanceling(any(), any());
    }

    @DisplayName("확정된 예약(RESERVED)의 결제는 수동 환불을 거절하고 일반 환불로 안내한다")
    @Test
    void manualRefund_reservedReservation_rejects() {
        Payment payment = manualReview(approvedPayment(10L, "payment-key"));
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));
        Reservation reserved = paymentPendingReservation();
        reserved.confirmPaid();
        when(reservationRepository.findById(1L)).thenReturn(Optional.of(reserved));

        assertThatThrownBy(() -> paymentManualActionService.manualRefund(10L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Reserved reservation must be refunded through the user refund API.");
        verify(paymentGateway, never()).cancel(any(), any(), any());
        verify(paymentTransactionService, never()).markCanceling(any(), any());
    }

    @DisplayName("수동 검토 대상이 아닌 결제는 수동 환불을 거절한다")
    @Test
    void manualRefund_notManualReview_rejects() {
        Payment payment = approvedPayment(10L, "payment-key");
        when(paymentRepository.findOneById(10L)).thenReturn(Optional.of(payment));

        assertThatThrownBy(() -> paymentManualActionService.manualRefund(10L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Only manual review required APPROVED, FULFILLMENT_FAILED, or compensating CANCELING payment can be manually refunded.");
    }

    // ---------------------------------------------------------------- fixtures

    private Payment manualReview(Payment payment) {
        ReflectionTestUtils.setField(payment, "manualReviewRequired", true);
        return payment;
    }

    private Payment confirmingPayment(Long id, String paymentKey) {
        Payment payment = Payment.ready(1L, 1L, "order-1", 10000L, PaymentProvider.TOSS);
        ReflectionTestUtils.setField(payment, "id", id);
        payment.confirming(paymentKey);
        return payment;
    }

    private Payment approvedPayment(Long id, String paymentKey) {
        Payment payment = confirmingPayment(id, paymentKey);
        payment.approve(paymentKey);
        return payment;
    }

    private Payment compensatingPayment(Long id, String paymentKey) {
        Payment payment = approvedPayment(id, paymentKey);
        payment.canceling(PaymentCancellationType.FULFILLMENT_COMPENSATION);
        return payment;
    }

    private Reservation paymentPendingReservation() {
        Reservation reservation = Reservation.hold(1L, 1L, 1L);
        reservation.paymentPending();
        return reservation;
    }
}
