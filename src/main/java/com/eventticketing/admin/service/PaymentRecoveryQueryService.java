package com.eventticketing.admin.service;

import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.global.exception.BusinessException;

import com.eventticketing.admin.dto.payment.PaymentFailureResponse;
import com.eventticketing.admin.dto.payment.PaymentGatewayComparisonResponse;
import com.eventticketing.admin.dto.payment.PaymentGatewayComparisonResponse.GatewayComparison;
import com.eventticketing.admin.dto.payment.PaymentGatewayComparisonResponse.GatewayLookupOutcome;
import com.eventticketing.admin.dto.payment.PaymentGatewayComparisonResponse.GatewaySnapshot;
import com.eventticketing.admin.dto.payment.PaymentRecoveryTargetResponse;
import com.eventticketing.core.payment.Payment;
import com.eventticketing.core.payment.PaymentRepository;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.core.payment.failure.PaymentFailureRepository;
import com.eventticketing.core.payment.gateway.PaymentGateway;
import com.eventticketing.core.payment.gateway.PaymentGatewayStatus;
import com.eventticketing.core.payment.gateway.PaymentLookupResult;
import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.core.reservation.ReservationRepository;
import com.eventticketing.core.reservation.ReservationStatus;
import com.eventticketing.global.response.PageResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * 운영자가 복구 대상·실패 이력·수동 검토 결제를 조회하는 관리자 전용 조회 서비스.
 * 상태를 바꾸는 복구 실행(자동 스케줄러·수동 트리거)은 core의 PaymentRecoveryService가 담당한다.
 */
@Service
@RequiredArgsConstructor
public class PaymentRecoveryQueryService {

    private static final Logger log = LoggerFactory.getLogger(PaymentRecoveryQueryService.class);

    private final PaymentRepository paymentRepository;
    private final ReservationRepository reservationRepository;
    private final PaymentFailureRepository paymentFailureRepository;
    private final PaymentGateway paymentGateway;

    @Transactional(readOnly = true)
    public PageResponse<PaymentRecoveryTargetResponse> getStuckPayments(
            PaymentStatus status,
            Duration minAge,
            Pageable pageable
    ) {
        validateRecoveryTargetStatus(status);
        LocalDateTime cutoff = LocalDateTime.now().minus(minAge);
        Page<Payment> payments = status == PaymentStatus.APPROVED
                ? paymentRepository.findApprovedRecoveryTargets(ReservationStatus.PAYMENT_PENDING, cutoff, pageable)
                : paymentRepository.findAllByStatusAndUpdatedAtBeforeOrderByUpdatedAtAsc(status, cutoff, pageable);
        return PageResponse.from(payments.map(PaymentRecoveryTargetResponse::from));
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentFailureResponse> getFailures(Boolean resolved, Pageable pageable) {
        if (resolved == null) {
            return PageResponse.from(paymentFailureRepository.findAllByOrderByCreatedAtDesc(pageable)
                    .map(PaymentFailureResponse::from));
        }

        return PageResponse.from(paymentFailureRepository.findAllByResolvedOrderByCreatedAtDesc(resolved, pageable)
                .map(PaymentFailureResponse::from));
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentRecoveryTargetResponse> getManualReviewPayments(Pageable pageable) {
        return PageResponse.from(paymentRepository.findAllByManualReviewRequiredTrue(pageable)
                .map(PaymentRecoveryTargetResponse::from));
    }

    /**
     * 자동 복구에서 이탈한 결제(manualReviewRequired)와 CANCEL_FAILED 결제의 로컬 상태를
     * PG 조회 결과와 대조한다. 조회 전용이며 결제·예약 상태를 바꾸지 않는다.
     *
     * <p>PG 조회(read timeout 5초)가 DB 커넥션을 점유하지 않도록 트랜잭션을 걸지 않고,
     * 로컬 스냅샷을 먼저 읽은 뒤 PG를 호출한다. PG 조회가 실패해도 오류로 끝내지 않고
     * {@code lookupOutcome}으로 구분해 로컬 상태는 항상 응답한다. 장애 상황 파악용 화면이
     * PG 장애에 같이 죽으면 안 되기 때문이다.
     */
    public PaymentGatewayComparisonResponse compareWithGateway(Long paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_NOT_FOUND, "Payment not found."));
        validateGatewayComparisonTarget(payment);

        return compare(payment);
    }

    /**
     * 원장이나 결제 조회 화면에서 선택한 일반 결제 한 건을 PG와 대사한다.
     * 기존 복구용 비교와 달리 상태 제한이 없으며 조회 전용이다.
     */
    public PaymentGatewayComparisonResponse reconcile(Long paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_NOT_FOUND, "Payment not found."));
        return compare(payment);
    }

    private PaymentGatewayComparisonResponse compare(Payment payment) {

        ReservationStatus reservationStatus = reservationRepository.findById(payment.getReservationId())
                .map(Reservation::getStatus)
                .orElse(null);
        List<PaymentFailureResponse> unresolvedFailures = paymentFailureRepository
                .findTop10ByPaymentIdAndResolvedFalseOrderByCreatedAtDesc(payment.getId())
                .stream()
                .map(PaymentFailureResponse::from)
                .toList();

        return buildComparison(payment, reservationStatus, unresolvedFailures);
    }

    private PaymentGatewayComparisonResponse buildComparison(
            Payment payment,
            ReservationStatus reservationStatus,
            List<PaymentFailureResponse> unresolvedFailures
    ) {
        PaymentRecoveryTargetResponse local = PaymentRecoveryTargetResponse.from(payment);

        if (payment.getPaymentKey() == null || payment.getPaymentKey().isBlank()) {
            return new PaymentGatewayComparisonResponse(
                    local, reservationStatus, unresolvedFailures,
                    GatewayLookupOutcome.PAYMENT_KEY_MISSING, null, null);
        }

        PaymentLookupResult lookupResult;
        try {
            lookupResult = paymentGateway.getPayment(payment.getPaymentKey());
        } catch (RuntimeException exception) {
            log.warn("Failed to look up payment {} (reservation {}) from gateway for comparison.",
                    payment.getId(), payment.getReservationId(), exception);
            return new PaymentGatewayComparisonResponse(
                    local, reservationStatus, unresolvedFailures,
                    GatewayLookupOutcome.LOOKUP_UNCERTAIN, null, null);
        }

        if (lookupResult.status() == PaymentGatewayStatus.NOT_FOUND) {
            return new PaymentGatewayComparisonResponse(
                    local, reservationStatus, unresolvedFailures,
                    GatewayLookupOutcome.NOT_FOUND, GatewaySnapshot.from(lookupResult), null);
        }

        boolean paymentKeyMatches = Objects.equals(payment.getPaymentKey(), lookupResult.paymentKey());
        boolean orderIdMatches = Objects.equals(payment.getOrderId(), lookupResult.orderId());
        boolean amountMatches = Objects.equals(payment.getAmount(), lookupResult.amount());
        boolean methodMatches = Objects.equals(
                payment.getMethod(),
                lookupResult.methodDetails() == null ? null : lookupResult.methodDetails().method());
        boolean statusMatches = gatewayStatusMatches(payment.getStatus(), lookupResult.status());
        GatewayComparison comparison = new GatewayComparison(
                paymentKeyMatches,
                orderIdMatches,
                amountMatches,
                methodMatches,
                statusMatches,
                paymentKeyMatches && orderIdMatches && amountMatches && methodMatches && statusMatches
        );
        return new PaymentGatewayComparisonResponse(
                local, reservationStatus, unresolvedFailures,
                GatewayLookupOutcome.FOUND, GatewaySnapshot.from(lookupResult), comparison);
    }

    private boolean gatewayStatusMatches(PaymentStatus localStatus, PaymentGatewayStatus gatewayStatus) {
        return switch (localStatus) {
            case READY -> gatewayStatus == PaymentGatewayStatus.READY;
            case CONFIRMING -> gatewayStatus == PaymentGatewayStatus.IN_PROGRESS
                    || gatewayStatus == PaymentGatewayStatus.DONE;
            case APPROVED -> gatewayStatus == PaymentGatewayStatus.DONE;
            case CANCELING -> gatewayStatus == PaymentGatewayStatus.DONE
                    || gatewayStatus == PaymentGatewayStatus.CANCELED
                    || gatewayStatus == PaymentGatewayStatus.PARTIAL_CANCELED;
            case CANCELED -> gatewayStatus == PaymentGatewayStatus.CANCELED
                    || gatewayStatus == PaymentGatewayStatus.PARTIAL_CANCELED;
            case CONFIRM_FAILED -> gatewayStatus == PaymentGatewayStatus.ABORTED
                    || gatewayStatus == PaymentGatewayStatus.EXPIRED;
            case CANCEL_FAILED -> gatewayStatus == PaymentGatewayStatus.DONE;
        };
    }

    /**
     * 정상 진행 중인 결제를 운영자가 습관적으로 PG 대조하는 것을 막는다. 대조가 필요한 상태는
     * 사람 개입 대기(manualReviewRequired)와 PG 확인 후 재개가 전제인 CANCEL_FAILED 두 가지다.
     */
    private void validateGatewayComparisonTarget(Payment payment) {
        if (!payment.isManualReviewRequired() && payment.getStatus() != PaymentStatus.CANCEL_FAILED) {
            throw new IllegalArgumentException(
                    "Only manual review required or CANCEL_FAILED payment can be compared with gateway.");
        }
    }

    private void validateRecoveryTargetStatus(PaymentStatus status) {
        if (status != PaymentStatus.CANCELING
                && status != PaymentStatus.APPROVED
                && status != PaymentStatus.CANCEL_FAILED) {
            throw new IllegalArgumentException(
                    "Only CANCELING, APPROVED, or CANCEL_FAILED payment can be queried as recovery target.");
        }
    }
}
