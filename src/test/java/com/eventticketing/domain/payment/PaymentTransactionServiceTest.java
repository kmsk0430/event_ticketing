package com.eventticketing.domain.payment;

import com.eventticketing.domain.payment.failure.PaymentFailureRepository;
import com.eventticketing.domain.reservation.Reservation;
import com.eventticketing.domain.reservation.ReservationRepository;
import com.eventticketing.domain.reservation.ReservationStatus;
import com.eventticketing.dto.payment.PaymentConfirmRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentTransactionServiceTest {

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private ReservationRepository reservationRepository;

    @Mock
    private PaymentFailureRepository paymentFailureRepository;

    @DisplayName("승인 시작은 결제를 CONFIRMING으로 바꾸고 예약을 PAYMENT_PENDING으로 보호한다")
    @Test
    void startConfirm_marksPaymentPending() {
        //given
        PaymentTransactionService service = new PaymentTransactionService(
                paymentRepository,
                reservationRepository,
                paymentFailureRepository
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
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CONFIRMING);
        assertThat(payment.getPaymentKey()).isEqualTo("payment-key");
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.PAYMENT_PENDING);
    }
}
