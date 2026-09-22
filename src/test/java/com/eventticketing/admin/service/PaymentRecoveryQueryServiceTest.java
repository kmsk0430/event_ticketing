package com.eventticketing.admin.service;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.admin.dto.payment.PaymentGatewayComparisonResponse;
import com.eventticketing.admin.dto.payment.PaymentGatewayComparisonResponse.GatewayLookupOutcome;
import com.eventticketing.core.payment.Payment;
import com.eventticketing.core.payment.PaymentCancellationType;
import com.eventticketing.core.payment.PaymentProvider;
import com.eventticketing.core.payment.PaymentRepository;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.core.payment.failure.PaymentFailure;
import com.eventticketing.core.payment.failure.PaymentFailureRepository;
import com.eventticketing.core.payment.failure.PaymentFailureType;
import com.eventticketing.core.payment.gateway.PaymentGateway;
import com.eventticketing.core.payment.gateway.PaymentGatewayStatus;
import com.eventticketing.core.payment.gateway.PaymentGatewayUncertainException;
import com.eventticketing.core.payment.gateway.PaymentLookupResult;
import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.core.reservation.ReservationRepository;
import com.eventticketing.core.reservation.ReservationStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentRecoveryQueryServiceTest {

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private ReservationRepository reservationRepository;

    @Mock
    private PaymentFailureRepository paymentFailureRepository;

    @Mock
    private PaymentGateway paymentGateway;

    @InjectMocks
    private PaymentRecoveryQueryService paymentRecoveryQueryService;

    @DisplayName("수동 검토 결제의 로컬 상태와 PG 조회 결과를 대조하고 어떤 상태도 바꾸지 않는다")
    @Test
    void compareWithGateway_found_allMatches() {
        Payment payment = manualReviewPayment(10L, 1L, 1L, "payment-key");
        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(reservationRepository.findById(1L)).thenReturn(Optional.of(paymentPendingReservation()));
        when(paymentFailureRepository.findTop10ByPaymentIdAndResolvedFalseOrderByCreatedAtDesc(10L))
                .thenReturn(List.of(PaymentFailure.unresolved(
                        10L, PaymentFailureType.RECOVERY_FAILED, new IllegalStateException("boom"))));
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult("payment-key", "order-1", 10000L, PaymentGatewayStatus.DONE));

        PaymentGatewayComparisonResponse response = paymentRecoveryQueryService.compareWithGateway(10L);

        assertThat(response.lookupOutcome()).isEqualTo(GatewayLookupOutcome.FOUND);
        assertThat(response.reservationStatus()).isEqualTo(ReservationStatus.PAYMENT_PENDING);
        assertThat(response.unresolvedFailures()).hasSize(1);
        assertThat(response.gateway().status()).isEqualTo(PaymentGatewayStatus.DONE);
        assertThat(response.comparison().paymentKeyMatches()).isTrue();
        assertThat(response.comparison().orderIdMatches()).isTrue();
        assertThat(response.comparison().amountMatches()).isTrue();
        assertThat(response.comparison().statusMatches()).isTrue();
        assertThat(response.comparison().matched()).isTrue();
        // 조회 전용 보장: 결제 상태·수동 검토 플래그가 그대로다.
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(payment.isManualReviewRequired()).isTrue();
    }

    @DisplayName("PG 응답 금액이 로컬과 다르면 불일치로 표시한다")
    @Test
    void compareWithGateway_amountMismatch() {
        Payment payment = manualReviewPayment(10L, 1L, 1L, "payment-key");
        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(reservationRepository.findById(1L)).thenReturn(Optional.of(paymentPendingReservation()));
        when(paymentFailureRepository.findTop10ByPaymentIdAndResolvedFalseOrderByCreatedAtDesc(10L))
                .thenReturn(List.of());
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult("payment-key", "order-1", 9000L, PaymentGatewayStatus.DONE));

        PaymentGatewayComparisonResponse response = paymentRecoveryQueryService.compareWithGateway(10L);

        assertThat(response.lookupOutcome()).isEqualTo(GatewayLookupOutcome.FOUND);
        assertThat(response.comparison().amountMatches()).isFalse();
        assertThat(response.comparison().paymentKeyMatches()).isTrue();
        assertThat(response.comparison().matched()).isFalse();
    }

    @DisplayName("PG에 결제가 없으면 NOT_FOUND로 응답하고 비교는 만들지 않는다")
    @Test
    void compareWithGateway_notFound() {
        Payment payment = manualReviewPayment(10L, 1L, 1L, "payment-key");
        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(reservationRepository.findById(1L)).thenReturn(Optional.of(paymentPendingReservation()));
        when(paymentFailureRepository.findTop10ByPaymentIdAndResolvedFalseOrderByCreatedAtDesc(10L))
                .thenReturn(List.of());
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult("payment-key", null, null, PaymentGatewayStatus.NOT_FOUND));

        PaymentGatewayComparisonResponse response = paymentRecoveryQueryService.compareWithGateway(10L);

        assertThat(response.lookupOutcome()).isEqualTo(GatewayLookupOutcome.NOT_FOUND);
        assertThat(response.gateway().status()).isEqualTo(PaymentGatewayStatus.NOT_FOUND);
        assertThat(response.comparison()).isNull();
    }

    @DisplayName("PG 조회가 timeout 등으로 실패해도 로컬 상태는 응답한다")
    @Test
    void compareWithGateway_lookupUncertain() {
        Payment payment = manualReviewPayment(10L, 1L, 1L, "payment-key");
        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(reservationRepository.findById(1L)).thenReturn(Optional.of(paymentPendingReservation()));
        when(paymentFailureRepository.findTop10ByPaymentIdAndResolvedFalseOrderByCreatedAtDesc(10L))
                .thenReturn(List.of());
        when(paymentGateway.getPayment("payment-key"))
                .thenThrow(new PaymentGatewayUncertainException("Toss payment lookup result is uncertain.", null));

        PaymentGatewayComparisonResponse response = paymentRecoveryQueryService.compareWithGateway(10L);

        assertThat(response.lookupOutcome()).isEqualTo(GatewayLookupOutcome.LOOKUP_UNCERTAIN);
        assertThat(response.gateway()).isNull();
        assertThat(response.payment().paymentId()).isEqualTo(10L);
    }

    @DisplayName("paymentKey가 없으면 PG를 호출하지 않고 조회 불가로 응답한다")
    @Test
    void compareWithGateway_paymentKeyMissing() {
        Payment payment = Payment.ready(1L, 1L, "order-1", 10000L, PaymentProvider.TOSS);
        ReflectionTestUtils.setField(payment, "id", 10L);
        ReflectionTestUtils.setField(payment, "manualReviewRequired", true);
        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(reservationRepository.findById(1L)).thenReturn(Optional.empty());
        when(paymentFailureRepository.findTop10ByPaymentIdAndResolvedFalseOrderByCreatedAtDesc(10L))
                .thenReturn(List.of());

        PaymentGatewayComparisonResponse response = paymentRecoveryQueryService.compareWithGateway(10L);

        assertThat(response.lookupOutcome()).isEqualTo(GatewayLookupOutcome.PAYMENT_KEY_MISSING);
        assertThat(response.gateway()).isNull();
        verify(paymentGateway, never()).getPayment(any());
    }

    @DisplayName("CANCEL_FAILED 결제는 수동 검토 플래그 없이도 PG 대조를 허용한다")
    @Test
    void compareWithGateway_cancelFailed_allowed() {
        Payment payment = cancelingPayment(10L, 1L, 1L, "payment-key", PaymentCancellationType.USER_REFUND);
        payment.cancelFail();
        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(reservationRepository.findById(1L)).thenReturn(Optional.of(paymentPendingReservation()));
        when(paymentFailureRepository.findTop10ByPaymentIdAndResolvedFalseOrderByCreatedAtDesc(10L))
                .thenReturn(List.of());
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult("payment-key", "order-1", 10000L, PaymentGatewayStatus.CANCELED));

        PaymentGatewayComparisonResponse response = paymentRecoveryQueryService.compareWithGateway(10L);

        assertThat(response.lookupOutcome()).isEqualTo(GatewayLookupOutcome.FOUND);
        assertThat(response.gateway().status()).isEqualTo(PaymentGatewayStatus.CANCELED);
    }

    @DisplayName("수동 검토 대상이 아닌 결제는 PG 대조를 거부한다")
    @Test
    void compareWithGateway_normalPayment_rejected() {
        Payment payment = approvedPayment(10L, 1L, 1L, "payment-key");
        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));

        assertThatThrownBy(() -> paymentRecoveryQueryService.compareWithGateway(10L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Only manual review required or CANCEL_FAILED payment can be compared with gateway.");
        verify(paymentGateway, never()).getPayment(any());
    }

    @DisplayName("일반 승인 결제도 단건 대사에서는 PG와 비교할 수 있다")
    @Test
    void reconcile_normalApprovedPayment_allowed() {
        Payment payment = approvedPayment(10L, 1L, 1L, "payment-key");
        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(reservationRepository.findById(1L)).thenReturn(Optional.of(paymentPendingReservation()));
        when(paymentFailureRepository.findTop10ByPaymentIdAndResolvedFalseOrderByCreatedAtDesc(10L))
                .thenReturn(List.of());
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult("payment-key", "order-1", 10000L, PaymentGatewayStatus.DONE));

        PaymentGatewayComparisonResponse response = paymentRecoveryQueryService.reconcile(10L);

        assertThat(response.lookupOutcome()).isEqualTo(GatewayLookupOutcome.FOUND);
        assertThat(response.comparison().statusMatches()).isTrue();
        assertThat(response.comparison().matched()).isTrue();
    }

    @DisplayName("로컬 승인 결제가 PG에서 취소 상태면 상태 불일치로 표시한다")
    @Test
    void reconcile_approvedButGatewayCanceled_statusMismatch() {
        Payment payment = approvedPayment(10L, 1L, 1L, "payment-key");
        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(reservationRepository.findById(1L)).thenReturn(Optional.of(paymentPendingReservation()));
        when(paymentFailureRepository.findTop10ByPaymentIdAndResolvedFalseOrderByCreatedAtDesc(10L))
                .thenReturn(List.of());
        when(paymentGateway.getPayment("payment-key"))
                .thenReturn(new PaymentLookupResult("payment-key", "order-1", 10000L, PaymentGatewayStatus.CANCELED));

        PaymentGatewayComparisonResponse response = paymentRecoveryQueryService.reconcile(10L);

        assertThat(response.comparison().statusMatches()).isFalse();
        assertThat(response.comparison().matched()).isFalse();
    }

    @DisplayName("존재하지 않는 결제는 PG 대조를 요청할 수 없다")
    @Test
    void compareWithGateway_paymentNotFound() {
        when(paymentRepository.findById(10L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> paymentRecoveryQueryService.compareWithGateway(10L))
                .isInstanceOf(BusinessException.class)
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

    private Payment approvedPayment(Long id, Long memberId, Long reservationId, String paymentKey) {
        Payment payment = Payment.ready(memberId, reservationId, "order-" + reservationId, 10000L, PaymentProvider.TOSS);
        ReflectionTestUtils.setField(payment, "id", id);
        payment.confirming(paymentKey);
        payment.approve(paymentKey);
        return payment;
    }

    private Payment cancelingPayment(
            Long id,
            Long memberId,
            Long reservationId,
            String paymentKey,
            PaymentCancellationType cancellationType
    ) {
        Payment payment = approvedPayment(id, memberId, reservationId, paymentKey);
        payment.canceling(cancellationType);
        return payment;
    }
}
