package com.eventticketing.domain.payment;

import com.eventticketing.domain.payment.gateway.PaymentConfirmResult;
import com.eventticketing.domain.payment.gateway.PaymentGateway;
import com.eventticketing.domain.payment.gateway.PaymentLookupResult;
import com.eventticketing.domain.payment.failure.PaymentFailureType;
import com.eventticketing.domain.reservation.Reservation;
import com.eventticketing.domain.reservation.ReservationDisplayResolver;
import com.eventticketing.domain.reservation.ReservationRepository;
import com.eventticketing.domain.reservation.ReservationService;
import com.eventticketing.domain.scheduleseat.ScheduleSeat;
import com.eventticketing.domain.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.dto.payment.PaymentConfirmRequest;
import com.eventticketing.dto.payment.PaymentReadyRequest;
import com.eventticketing.dto.payment.PaymentReadyResponse;
import com.eventticketing.dto.payment.PaymentResponse;
import com.eventticketing.dto.payment.PaymentSummaryResponse;
import com.eventticketing.dto.reservation.ReservationDisplay;
import com.eventticketing.global.response.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PaymentService {

    private static final int RESERVATION_CONFIRM_MAX_ATTEMPTS = 3;
    private static final long RESERVATION_CONFIRM_RETRY_DELAY_MILLIS = 100L;
    private static final String FULFILLMENT_CANCEL_REASON = "Reservation confirmation failed.";
    private static final String REFUND_CANCEL_REASON = "Customer requested refund.";

    private final PaymentRepository paymentRepository;
    private final ReservationRepository reservationRepository;
    private final ReservationService reservationService;
    private final PaymentGateway paymentGateway;
    private final PaymentTransactionService paymentTransactionService;
    private final ReservationDisplayResolver reservationDisplayResolver;
    private final ScheduleSeatRepository scheduleSeatRepository;

    @Value("${payment.toss.client-key:}")
    private String tossClientKey;

    @Value("${payment.toss.success-url:http://localhost:3000/payments/toss/success}")
    private String tossSuccessUrl;

    @Value("${payment.toss.fail-url:http://localhost:3000/payments/toss/fail}")
    private String tossFailUrl;

    @Transactional
    public PaymentReadyResponse ready(Long memberId, PaymentReadyRequest request) {
        Reservation reservation = reservationRepository.findByIdAndMemberIdForUpdate(request.reservationId(), memberId)
                .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));
        reservation.validatePayable();
        ScheduleSeat scheduleSeat = scheduleSeatRepository.findById(reservation.getScheduleSeatId())
                .orElseThrow(() -> new IllegalArgumentException("Schedule seat not found."));

        if (paymentRepository.existsByReservationIdAndStatusIn(
                reservation.getId(),
                List.of(
                        PaymentStatus.READY,
                        PaymentStatus.CONFIRMING,
                        PaymentStatus.APPROVED,
                        PaymentStatus.FULFILLMENT_FAILED,
                        PaymentStatus.CANCELING,
                        PaymentStatus.CANCEL_FAILED
                )
        )) {
            throw new IllegalStateException("Payment already exists.");
        }

        String orderId = "reservation-%d-%s".formatted(reservation.getId(), UUID.randomUUID());
        Payment payment = Payment.ready(
                memberId,
                reservation.getId(),
                orderId,
                scheduleSeat.getPrice(),
                PaymentProvider.TOSS
        );
        Payment savedPayment = paymentRepository.save(payment);

        return PaymentReadyResponse.from(
                savedPayment,
                tossClientKey,
                "Reservation " + reservation.getId(),
                tossSuccessUrl,
                tossFailUrl
        );
    }

    public PaymentResponse confirm(Long memberId, PaymentConfirmRequest request) {
        PaymentConfirmOperation operation = paymentTransactionService.startConfirm(memberId, request);

        PaymentConfirmResult result;
        try {
            result = paymentGateway.confirm(
                    request.paymentKey(),
                    request.orderId(),
                    request.amount()
            );
            validateGatewayResult(request, result);
        } catch (RuntimeException exception) {
            PaymentResponse recoveredResponse = recoverConfirmingAfterGatewayException(operation, exception);
            if (recoveredResponse != null) {
                return recoveredResponse;
            }
            throw exception;
        }

        Payment approvedPayment = paymentTransactionService.markApproved(operation.paymentId(), result.paymentKey());

        try {
            finalizeApprovedPaymentWithRetry(operation.paymentId());
        } catch (RuntimeException exception) {
            paymentTransactionService.markFulfillmentFailed(operation.paymentId());
            paymentTransactionService.recordFailure(operation.paymentId(), PaymentFailureType.FULFILLMENT_FAILED, exception);
            cancelAfterFulfillmentFailed(operation.paymentId(), result.paymentKey(), exception);
            throw exception;
        }

        return PaymentResponse.from(approvedPayment);
    }

    public PaymentResponse refund(Long memberId, Long reservationId) {
        PaymentRefundOperation operation = paymentTransactionService.startRefund(memberId, reservationId);

        try {
            paymentGateway.cancel(operation.paymentKey(), REFUND_CANCEL_REASON);
        } catch (RuntimeException exception) {
            paymentTransactionService.markCancelFailed(operation.paymentId());
            paymentTransactionService.recordFailure(operation.paymentId(), PaymentFailureType.CANCEL_FAILED, exception);
            throw exception;
        }

        // PG 취소 성공 후 결제 CANCELED + 예약 REFUNDED + 좌석 AVAILABLE를 단일 트랜잭션으로 마무리한다.
        // 여기서 실패하면 결제는 CANCELING으로 남고, 복구 스케줄러가 멱등 재취소로 마저 처리한다.
        Payment canceledPayment = finalizeRefundWithRetry(operation.paymentId());

        return PaymentResponse.from(canceledPayment);
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentSummaryResponse> getMyPayments(Long memberId, Pageable pageable) {
        Page<Payment> payments = paymentRepository.findAllByMemberId(memberId, pageable);

        List<Long> reservationIds = payments.getContent().stream()
                .map(Payment::getReservationId)
                .distinct()
                .toList();
        Map<Long, Reservation> reservations = reservationRepository.findAllById(reservationIds).stream()
                .collect(Collectors.toMap(Reservation::getId, Function.identity()));
        Map<Long, ReservationDisplay> displays =
                reservationDisplayResolver.resolve(List.copyOf(reservations.values()));

        return PageResponse.from(payments.map(payment -> {
            Reservation reservation = reservations.get(payment.getReservationId());
            ReservationDisplay display = reservation == null ? null : displays.get(reservation.getId());
            return PaymentSummaryResponse.of(payment, display);
        }));
    }

    @Transactional(readOnly = true)
    public PaymentResponse getPayment(Long memberId, Long paymentId) {
        Payment payment = paymentRepository.findByIdAndMemberId(paymentId, memberId)
                .orElseThrow(() -> new IllegalArgumentException("Payment not found."));

        return PaymentResponse.from(payment);
    }

    private Payment finalizeRefundWithRetry(Long paymentId) {
        int attempt = 1;
        while (true) {
            try {
                return reservationService.finalizeRefund(paymentId);
            } catch (TransientDataAccessException exception) {
                if (attempt >= RESERVATION_CONFIRM_MAX_ATTEMPTS) {
                    throw exception;
                }
                sleepBeforeRetry(attempt);
                attempt++;
            }
        }
    }

    private Payment finalizeApprovedPaymentWithRetry(Long paymentId) {
        int attempt = 1;
        while (true) {
            try {
                return reservationService.finalizeApprovedPayment(paymentId);
            } catch (TransientDataAccessException exception) {
                if (attempt >= RESERVATION_CONFIRM_MAX_ATTEMPTS) {
                    throw exception;
                }
                sleepBeforeRetry(attempt);
                attempt++;
            }
        }
    }

    private Payment finalizeFulfillmentCompensationWithRetry(Long paymentId) {
        int attempt = 1;
        while (true) {
            try {
                return reservationService.finalizeFulfillmentCompensation(paymentId);
            } catch (TransientDataAccessException exception) {
                if (attempt >= RESERVATION_CONFIRM_MAX_ATTEMPTS) {
                    throw exception;
                }
                sleepBeforeRetry(attempt);
                attempt++;
            }
        }
    }

    private void validateGatewayResult(PaymentConfirmRequest request, PaymentConfirmResult result) {
        if (result == null
                || !request.paymentKey().equals(result.paymentKey())
                || !request.orderId().equals(result.orderId())
                || !request.amount().equals(result.amount())) {
            throw new IllegalStateException("Payment confirm result does not match.");
        }
    }

    private PaymentResponse recoverConfirmingAfterGatewayException(
            PaymentConfirmOperation operation,
            RuntimeException originalException
    ) {
        PaymentLookupResult lookupResult;
        try {
            lookupResult = paymentGateway.getPayment(operation.paymentKey());
        } catch (RuntimeException lookupException) {
            originalException.addSuppressed(lookupException);
            return null;
        }

        if (lookupResult.isApproved()) {
            validateLookupResult(operation, lookupResult);
            Payment approvedPayment = paymentTransactionService.markApproved(
                    operation.paymentId(),
                    lookupResult.paymentKey()
            );
            try {
                finalizeApprovedPaymentWithRetry(operation.paymentId());
            } catch (RuntimeException fulfillmentException) {
                paymentTransactionService.markFulfillmentFailed(operation.paymentId());
                paymentTransactionService.recordFailure(
                        operation.paymentId(),
                        PaymentFailureType.FULFILLMENT_FAILED,
                        fulfillmentException
                );
                cancelAfterFulfillmentFailed(
                        operation.paymentId(),
                        lookupResult.paymentKey(),
                        fulfillmentException
                );
                throw fulfillmentException;
            }
            return PaymentResponse.from(approvedPayment);
        }

        if (lookupResult.isFailed()) {
            releaseConfirmFailedAfterGatewayException(operation.paymentId(), originalException);
            paymentTransactionService.recordFailure(
                    operation.paymentId(),
                    PaymentFailureType.CONFIRM_FAILED,
                    originalException
            );
        }

        return null;
    }

    private void validateLookupResult(PaymentConfirmOperation operation, PaymentLookupResult result) {
        if (result == null
                || !operation.paymentKey().equals(result.paymentKey())
                || !operation.orderId().equals(result.orderId())
                || !operation.amount().equals(result.amount())) {
            throw new IllegalStateException("Payment lookup result does not match.");
        }
    }

    private void releaseConfirmFailedAfterGatewayException(Long paymentId, RuntimeException originalException) {
        try {
            reservationService.releaseConfirmFailed(paymentId);
        } catch (RuntimeException releaseException) {
            originalException.addSuppressed(releaseException);
        }
    }

    private void sleepBeforeRetry(int attempt) {
        try {
            Thread.sleep(RESERVATION_CONFIRM_RETRY_DELAY_MILLIS * attempt);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Reservation confirmation retry interrupted.", exception);
        }
    }

    private void cancelAfterFulfillmentFailed(
            Long paymentId,
            String paymentKey,
            RuntimeException originalException
    ) {
        paymentTransactionService.markCanceling(paymentId, PaymentCancellationType.FULFILLMENT_COMPENSATION);
        try {
            paymentGateway.cancel(paymentKey, FULFILLMENT_CANCEL_REASON);
        } catch (RuntimeException exception) {
            paymentTransactionService.markCancelFailed(paymentId);
            paymentTransactionService.recordFailure(paymentId, PaymentFailureType.CANCEL_FAILED, exception);
            originalException.addSuppressed(exception);
            return;
        }

        try {
            finalizeFulfillmentCompensationWithRetry(paymentId);
        } catch (RuntimeException exception) {
            originalException.addSuppressed(exception);
        }
    }
}
