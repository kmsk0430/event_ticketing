package com.eventticketing.core.payment;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;
import com.eventticketing.core.event.EventSchedule;
import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.core.payment.failure.PaymentFailureRepository;
import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.core.reservation.ReservationRepository;
import com.eventticketing.core.reservation.ReservationStatus;
import com.eventticketing.core.payment.PaymentConfirmRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import com.eventticketing.core.payment.ledger.PaymentLedgerRecorder;

@ExtendWith(MockitoExtension.class)
class PaymentTransactionServiceTest {

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private ReservationRepository reservationRepository;

    @Mock
    private EventScheduleRepository eventScheduleRepository;

    @Mock
    private PaymentFailureRepository paymentFailureRepository;

    @Mock
    private PaymentLedgerRecorder paymentLedgerRecorder;

    @Mock
    private jakarta.persistence.EntityManager entityManager;

    @DisplayName("승인 시작은 결제를 CONFIRMING으로 바꾸고 예약을 PAYMENT_PENDING으로 보호한다")
    @Test
    void startConfirm_marksPaymentPending() {
        //given
        PaymentTransactionService service = new PaymentTransactionService(
                paymentRepository,
                reservationRepository,
                eventScheduleRepository,
                paymentFailureRepository,
                paymentLedgerRecorder, entityManager
        );
        Payment payment = Payment.ready(1L, 2L, "order-1", 10000L, PaymentProvider.TOSS);
        ReflectionTestUtils.setField(payment, "id", 10L);
        Reservation reservation = Reservation.hold(1L, 1L, 1L);

        PaymentConfirmRequest request = new PaymentConfirmRequest("payment-key", "order-1", 10000L);
        when(paymentRepository.findByOrderIdAndMemberId("order-1", 1L)).thenReturn(Optional.of(payment));
        when(reservationRepository.findByIdAndMemberIdForUpdate(2L, 1L)).thenReturn(Optional.of(reservation));

        //when
        PaymentConfirmOperation operation = service.startConfirm(1L, request);

        //then
        assertThat(operation.paymentId()).isEqualTo(10L);
        assertThat(operation.memberId()).isEqualTo(1L);
        assertThat(operation.gatewayConfirmRequired()).isTrue();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CONFIRMING);
        assertThat(payment.getPaymentKey()).isEqualTo("payment-key");
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.PAYMENT_PENDING);
    }

    @DisplayName("동일한 CONFIRMING 승인 요청은 PG confirm 재호출 없이 이어받는다")
    @Test
    void startConfirm_resumesConfirming() {
        PaymentTransactionService service = service();
        Payment payment = Payment.ready(1L, 2L, "order-1", 10000L, PaymentProvider.TOSS);
        ReflectionTestUtils.setField(payment, "id", 10L);
        payment.confirming("payment-key");
        Reservation reservation = Reservation.hold(1L, 1L, 1L);
        reservation.paymentPending();
        PaymentConfirmRequest request = new PaymentConfirmRequest("payment-key", "order-1", 10000L);
        when(paymentRepository.findByOrderIdAndMemberId("order-1", 1L)).thenReturn(Optional.of(payment));
        when(reservationRepository.findByIdAndMemberIdForUpdate(2L, 1L)).thenReturn(Optional.of(reservation));

        PaymentConfirmOperation operation = service.startConfirm(1L, request);

        assertThat(operation.gatewayConfirmRequired()).isFalse();
        assertThat(operation.payment()).isSameAs(payment);
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CONFIRMING);
    }

    @DisplayName("이미 확정된 APPROVED 승인 요청은 기존 결제를 반환하고 PG 재승인을 생략한다")
    @Test
    void startConfirm_resumesApprovedAndReserved() {
        PaymentTransactionService service = service();
        Payment payment = Payment.ready(1L, 2L, "order-1", 10000L, PaymentProvider.TOSS);
        ReflectionTestUtils.setField(payment, "id", 10L);
        payment.confirming("payment-key");
        payment.approve("payment-key");
        Reservation reservation = Reservation.hold(1L, 1L, 1L);
        reservation.paymentPending();
        reservation.confirmPaid();
        PaymentConfirmRequest request = new PaymentConfirmRequest("payment-key", "order-1", 10000L);
        when(paymentRepository.findByOrderIdAndMemberId("order-1", 1L)).thenReturn(Optional.of(payment));
        when(reservationRepository.findByIdAndMemberIdForUpdate(2L, 1L)).thenReturn(Optional.of(reservation));

        PaymentConfirmOperation operation = service.startConfirm(1L, request);

        assertThat(operation.gatewayConfirmRequired()).isFalse();
        assertThat(operation.payment()).isSameAs(payment);
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.RESERVED);
    }

    @DisplayName("승인 재요청의 paymentKey가 기존 요청과 다르면 거절한다")
    @Test
    void startConfirm_reentryWithDifferentPaymentKey_rejected() {
        PaymentTransactionService service = service();
        Payment payment = Payment.ready(1L, 2L, "order-1", 10000L, PaymentProvider.TOSS);
        payment.confirming("original-key");
        Reservation reservation = Reservation.hold(1L, 1L, 1L);
        reservation.paymentPending();
        when(paymentRepository.findByOrderIdAndMemberId("order-1", 1L)).thenReturn(Optional.of(payment));
        when(reservationRepository.findByIdAndMemberIdForUpdate(2L, 1L)).thenReturn(Optional.of(reservation));

        assertThatThrownBy(() -> service.startConfirm(
                1L, new PaymentConfirmRequest("different-key", "order-1", 10000L)))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.PAYMENT_KEY_MISMATCH);
    }

    @DisplayName("첫 환불 요청은 APPROVED를 CANCELING으로 바꾸고 PG 취소가 필요함을 반환한다")
    @Test
    void startRefund_startsCanceling() {
        PaymentTransactionService service = service();
        Payment payment = approvedPayment();
        Reservation reservation = reservedReservation();
        when(reservationRepository.findByIdAndMemberIdForUpdate(2L, 1L)).thenReturn(Optional.of(reservation));
        when(paymentRepository.findFirstByReservationIdAndMemberIdAndStatusInOrderByCreatedAtDesc(eq(2L), eq(1L), any()))
                .thenReturn(Optional.of(payment));
        when(eventScheduleRepository.findById(1L)).thenReturn(Optional.of(scheduleStartingIn(Duration.ofHours(1))));

        PaymentRefundOperation operation = service.startRefund(1L, 2L);

        assertThat(operation.gatewayCancelRequired()).isTrue();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CANCELING);
        assertThat(payment.getCancellationType()).isEqualTo(PaymentCancellationType.USER_REFUND);
    }

    @DisplayName("공연이 시작된 회차의 결제는 환불을 시작하지 않고 거절한다")
    @Test
    void startRefund_afterShowtime_rejected() {
        PaymentTransactionService service = service();
        Payment payment = approvedPayment();
        Reservation reservation = reservedReservation();
        when(reservationRepository.findByIdAndMemberIdForUpdate(2L, 1L)).thenReturn(Optional.of(reservation));
        when(paymentRepository.findFirstByReservationIdAndMemberIdAndStatusInOrderByCreatedAtDesc(eq(2L), eq(1L), any()))
                .thenReturn(Optional.of(payment));
        when(eventScheduleRepository.findById(1L)).thenReturn(Optional.of(scheduleStartingIn(Duration.ofMinutes(-1))));

        assertThatThrownBy(() -> service.startRefund(1L, 2L))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.REFUND_NOT_ALLOWED_AFTER_START);
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.RESERVED);
    }

    @DisplayName("공연 시작 전에 시작된 환불의 재요청은 공연이 시작된 뒤에도 이어서 처리한다")
    @Test
    void startRefund_resumesCanceling_afterShowtime() {
        PaymentTransactionService service = service();
        Payment payment = approvedPayment();
        payment.canceling(PaymentCancellationType.USER_REFUND);
        Reservation reservation = reservedReservation();
        when(reservationRepository.findByIdAndMemberIdForUpdate(2L, 1L)).thenReturn(Optional.of(reservation));
        when(paymentRepository.findFirstByReservationIdAndMemberIdAndStatusInOrderByCreatedAtDesc(eq(2L), eq(1L), any()))
                .thenReturn(Optional.of(payment));

        PaymentRefundOperation operation = service.startRefund(1L, 2L);

        assertThat(operation.gatewayCancelRequired()).isFalse();
        verify(eventScheduleRepository, never()).findById(any());
    }

    @DisplayName("CANCELING 환불 재요청은 PG 취소를 중복 시작하지 않는다")
    @Test
    void startRefund_resumesCanceling() {
        PaymentTransactionService service = service();
        Payment payment = approvedPayment();
        payment.canceling(PaymentCancellationType.USER_REFUND);
        Reservation reservation = reservedReservation();
        when(reservationRepository.findByIdAndMemberIdForUpdate(2L, 1L)).thenReturn(Optional.of(reservation));
        when(paymentRepository.findFirstByReservationIdAndMemberIdAndStatusInOrderByCreatedAtDesc(eq(2L), eq(1L), any()))
                .thenReturn(Optional.of(payment));

        PaymentRefundOperation operation = service.startRefund(1L, 2L);

        assertThat(operation.gatewayCancelRequired()).isFalse();
        assertThat(operation.payment()).isSameAs(payment);
    }

    @DisplayName("완료된 사용자 환불 재요청은 기존 결제 결과를 반환한다")
    @Test
    void startRefund_returnsCanceledRefund() {
        PaymentTransactionService service = service();
        Payment payment = approvedPayment();
        payment.canceling(PaymentCancellationType.USER_REFUND);
        payment.cancel();
        Reservation reservation = reservedReservation();
        reservation.refund();
        when(reservationRepository.findByIdAndMemberIdForUpdate(2L, 1L)).thenReturn(Optional.of(reservation));
        when(paymentRepository.findFirstByReservationIdAndMemberIdAndStatusInOrderByCreatedAtDesc(eq(2L), eq(1L), any()))
                .thenReturn(Optional.of(payment));

        PaymentRefundOperation operation = service.startRefund(1L, 2L);

        assertThat(operation.gatewayCancelRequired()).isFalse();
        assertThat(operation.payment().getStatus()).isEqualTo(PaymentStatus.CANCELED);
    }

    @DisplayName("CANCEL_FAILED 환불 재요청은 자동 PG 재취소 대신 수동 검토를 요구한다")
    @Test
    void startRefund_cancelFailed_requiresManualReview() {
        PaymentTransactionService service = service();
        Payment payment = approvedPayment();
        payment.canceling(PaymentCancellationType.USER_REFUND);
        payment.cancelFail();
        Reservation reservation = reservedReservation();
        when(reservationRepository.findByIdAndMemberIdForUpdate(2L, 1L)).thenReturn(Optional.of(reservation));
        when(paymentRepository.findFirstByReservationIdAndMemberIdAndStatusInOrderByCreatedAtDesc(eq(2L), eq(1L), any()))
                .thenReturn(Optional.of(payment));

        assertThatThrownBy(() -> service.startRefund(1L, 2L))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.REFUND_REQUIRES_MANUAL_REVIEW);
    }

    @DisplayName("CANCEL_FAILED 운영 재개는 기존 멱등키를 유지하며 CANCELING으로 전환한다")
    @Test
    void resumeCancelFailed_reusesOperationIdentity() {
        PaymentTransactionService service = service();
        Payment payment = approvedPayment();
        payment.canceling(PaymentCancellationType.USER_REFUND);
        String idempotencyKey = payment.getCancellationIdempotencyKey();
        payment.cancelFail();
        when(paymentRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(payment));

        Payment resumed = service.resumeCancelFailed(10L);

        assertThat(resumed.getStatus()).isEqualTo(PaymentStatus.CANCELING);
        assertThat(resumed.getCancellationIdempotencyKey()).isEqualTo(idempotencyKey);
        assertThat(resumed.getRecoveryRetryCount()).isZero();
    }

    @DisplayName("멱등키가 없는 과거 CANCEL_FAILED 데이터는 안전한 재개를 거절한다")
    @Test
    void resumeCancelFailed_withoutOperationIdentity_rejected() {
        PaymentTransactionService service = service();
        Payment payment = approvedPayment();
        payment.canceling(PaymentCancellationType.USER_REFUND);
        payment.cancelFail();
        ReflectionTestUtils.setField(payment, "cancellationIdempotencyKey", null);
        when(paymentRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(payment));

        assertThatThrownBy(() -> service.resumeCancelFailed(10L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Cancellation operation identity is required for safe retry.");
    }

    private Payment approvedPayment() {
        Payment payment = Payment.ready(1L, 2L, "order-1", 10000L, PaymentProvider.TOSS);
        ReflectionTestUtils.setField(payment, "id", 10L);
        payment.confirming("payment-key");
        payment.approve("payment-key");
        return payment;
    }

    private EventSchedule scheduleStartingIn(Duration offset) {
        LocalDateTime startsAt = LocalDateTime.now().plus(offset);
        return EventSchedule.create(1L, startsAt, startsAt.plusHours(2));
    }

    private Reservation reservedReservation() {
        Reservation reservation = Reservation.hold(1L, 1L, 1L);
        reservation.paymentPending();
        reservation.confirmPaid();
        return reservation;
    }

    private PaymentTransactionService service() {
        return new PaymentTransactionService(
                paymentRepository,
                reservationRepository,
                eventScheduleRepository,
                paymentFailureRepository,
                paymentLedgerRecorder,
                entityManager);
    }
}
