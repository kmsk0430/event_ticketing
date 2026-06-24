package com.eventticketing.domain.payment.recovery;

import com.eventticketing.domain.payment.Payment;
import com.eventticketing.domain.payment.PaymentCancellationType;
import com.eventticketing.domain.payment.PaymentProvider;
import com.eventticketing.domain.payment.PaymentRepository;
import com.eventticketing.domain.payment.PaymentStatus;
import com.eventticketing.domain.payment.gateway.PaymentCancelResult;
import com.eventticketing.domain.payment.gateway.PaymentGateway;
import com.eventticketing.domain.reservation.ReservationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentRecoveryServiceTest {

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private PaymentGateway paymentGateway;

    @Mock
    private ReservationService reservationService;

    @InjectMocks
    private PaymentRecoveryService paymentRecoveryService;

    @DisplayName("CANCELING에 멈춘 결제는 멱등 재취소 후 결제/예약/좌석을 한 번에 마무리한다")
    @Test
    void recoverStuckCancelations_success() {
        //given
        Payment cancelingPayment = cancelingPayment(10L, 1L, 1L, "payment-key", PaymentCancellationType.USER_REFUND);
        when(paymentRepository.findByStatusAndUpdatedAtBeforeOrderByUpdatedAtAsc(
                eq(PaymentStatus.CANCELING), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(cancelingPayment));
        when(paymentGateway.cancel("payment-key", "Payment cancellation recovery."))
                .thenReturn(new PaymentCancelResult("payment-key", "order-1", 10000L));

        //when
        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckCancelations(Duration.ZERO);

        //then
        assertThat(result.scanned()).isEqualTo(1);
        assertThat(result.recovered()).isEqualTo(1);
        assertThat(result.failed()).isZero();
        verify(paymentGateway).cancel("payment-key", "Payment cancellation recovery.");
        verify(reservationService).finalizeRefund(10L);
    }

    @DisplayName("PG 재취소가 실패하면 예약 마무리는 시도하지 않고 다음 실행으로 미룬다")
    @Test
    void recoverStuckCancelations_gatewayFail_skip() {
        //given
        Payment cancelingPayment = cancelingPayment(10L, 1L, 1L, "payment-key", PaymentCancellationType.USER_REFUND);
        when(paymentRepository.findByStatusAndUpdatedAtBeforeOrderByUpdatedAtAsc(
                eq(PaymentStatus.CANCELING), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(cancelingPayment));
        doThrow(new IllegalStateException("Toss cancel failed."))
                .when(paymentGateway).cancel("payment-key", "Payment cancellation recovery.");

        //when
        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckCancelations(Duration.ZERO);

        //then
        assertThat(result.scanned()).isEqualTo(1);
        assertThat(result.recovered()).isZero();
        assertThat(result.failed()).isEqualTo(1);
        verify(reservationService, never()).finalizeRefund(any());
        verify(reservationService, never()).finalizeFulfillmentCompensation(any());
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
        when(paymentRepository.findByStatusAndUpdatedAtBeforeOrderByUpdatedAtAsc(
                eq(PaymentStatus.CANCELING), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(cancelingPayment));
        when(paymentGateway.cancel("payment-key", "Payment cancellation recovery."))
                .thenReturn(new PaymentCancelResult("payment-key", "order-1", 10000L));

        //when
        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckCancelations(Duration.ZERO);

        //then
        assertThat(result.scanned()).isEqualTo(1);
        assertThat(result.recovered()).isEqualTo(1);
        assertThat(result.failed()).isZero();
        verify(reservationService).finalizeFulfillmentCompensation(10L);
        verify(reservationService, never()).finalizeRefund(any());
    }

    @DisplayName("한 건의 마무리 실패가 배치 전체를 중단시키지 않고 나머지를 계속 처리한다")
    @Test
    void recoverStuckCancelations_oneFails_othersContinue() {
        //given
        Payment first = cancelingPayment(10L, 1L, 1L, "payment-key-1", PaymentCancellationType.USER_REFUND);
        Payment second = cancelingPayment(20L, 2L, 2L, "payment-key-2", PaymentCancellationType.USER_REFUND);
        when(paymentRepository.findByStatusAndUpdatedAtBeforeOrderByUpdatedAtAsc(
                eq(PaymentStatus.CANCELING), any(LocalDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(first, second));
        when(paymentGateway.cancel(any(), eq("Payment cancellation recovery.")))
                .thenReturn(new PaymentCancelResult("payment-key", "order", 10000L));
        doThrow(new IllegalArgumentException("Schedule seat not found."))
                .when(reservationService).finalizeRefund(10L);

        //when
        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckCancelations(Duration.ZERO);

        //then
        assertThat(result.scanned()).isEqualTo(2);
        assertThat(result.recovered()).isEqualTo(1);
        assertThat(result.failed()).isEqualTo(1);
        verify(reservationService).finalizeRefund(20L);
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
        payment.confirming();
        payment.approve(paymentKey);
        payment.canceling(cancellationType);
        return payment;
    }
}
