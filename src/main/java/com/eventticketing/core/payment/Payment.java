package com.eventticketing.core.payment;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.global.config.jpa.BaseEntity;
import com.eventticketing.global.config.jpa.EnumConverters;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import com.eventticketing.core.payment.gateway.PaymentMethodDetails;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;
import com.eventticketing.core.payment.recovery.PaymentRecoveryClaimLostException;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "payment", indexes = {
        // 복구 스케줄러가 CANCELING에 오래 머문 결제를 조회하는 경로. 데이터 증가 시 풀스캔 방지.
        @Index(name = "idx_payment_status_updated_at", columnList = "status, updated_at"),
        // 결제 준비·예약 취소·만료 스케줄러가 예약별 READY/진행 중 결제를 찾는 경로. 락 조회가 범위 락으로 번지지 않게 한다.
        @Index(name = "idx_payment_reservation_status", columnList = "reservation_id, status")
})
public class Payment extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long memberId;

    @Column(nullable = false)
    private Long reservationId;

    @Column(nullable = false, unique = true)
    private String orderId;

    private String paymentKey;

    @Column(nullable = false)
    private Long amount;

    @Convert(converter = EnumConverters.PaymentStatusConverter.class)
    @Column(nullable = false, length = 30)
    private PaymentStatus status;

    @Convert(converter = EnumConverters.PaymentProviderConverter.class)
    @Column(nullable = false, length = 20)
    private PaymentProvider provider;

    @Convert(converter = EnumConverters.PaymentCancellationTypeConverter.class)
    @Column(length = 30)
    private PaymentCancellationType cancellationType;

    // 동일한 PG 취소 작업의 최초 호출·timeout 복구·수동 재시도가 공유하는 고정 멱등키.
    @Column(length = 36)
    private String cancellationIdempotencyKey;

    private String method;

    private String cardIssuerCode;

    private String cardAcquirerCode;

    private String cardNumber;

    private String cardType;

    private Integer installmentPlanMonths;

    private String receiptUrl;

    private OffsetDateTime approvedAt;

    private String easyPayProvider;

    // 복구 재시도 제어 상태. 감사 이력(PaymentFailure)과 분리해 여기(애그리거트)에 둔다.
    @Column(nullable = false)
    private int recoveryRetryCount;

    // 다음 복구 재시도 가능 시각(백오프). null이면 아직 재시도 예약이 없다(최초 나이 가드 대상).
    private LocalDateTime nextRecoveryAt;

    @Column(length = 36)
    private String recoveryToken;

    private LocalDateTime recoveryLeaseUntil;

    // 자동 재시도 한도 초과 또는 자동 판단 불가로 사람 개입이 필요한 상태. 복구 스케줄러 대상에서 제외한다.
    @Column(nullable = false)
    private boolean manualReviewRequired;

    @Builder
    private Payment(
            Long memberId,
            Long reservationId,
            String orderId,
            String paymentKey,
            Long amount,
            PaymentStatus status,
            PaymentProvider provider
    ) {
        this.memberId = memberId;
        this.reservationId = reservationId;
        this.orderId = orderId;
        this.paymentKey = paymentKey;
        this.amount = amount;
        this.status = status;
        this.provider = provider;
    }

    public static Payment ready(Long memberId, Long reservationId, String orderId, Long amount, PaymentProvider provider) {
        return Payment.builder()
                .memberId(memberId)
                .reservationId(reservationId)
                .orderId(orderId)
                .amount(amount)
                .status(PaymentStatus.READY)
                .provider(provider)
                .build();
    }

    public void approve(String paymentKey) {
        approve(paymentKey, null);
    }

    public void approve(String paymentKey, PaymentMethodDetails methodDetails) {
        if (this.status == PaymentStatus.APPROVED && Objects.equals(this.paymentKey, paymentKey)) {
            return;
        }
        validateConfirming();
        this.paymentKey = paymentKey;
        this.status = PaymentStatus.APPROVED;
        applyMethodDetails(methodDetails);
    }

    public void validateReady() {
        if (this.status != PaymentStatus.READY) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_INVALID, "Only ready payment can be approved.");
        }
    }

    public void confirming(String paymentKey) {
        validateReady();
        this.paymentKey = paymentKey;
        this.status = PaymentStatus.CONFIRMING;
    }

    public void confirmFail(String paymentKey) {
        if (this.status == PaymentStatus.CONFIRM_FAILED && Objects.equals(this.paymentKey, paymentKey)) {
            return;
        }
        if (this.status != PaymentStatus.CONFIRMING) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_INVALID, "Only confirming payment can fail confirm.");
        }
        this.paymentKey = paymentKey;
        this.status = PaymentStatus.CONFIRM_FAILED;
    }

    public void canceling(PaymentCancellationType cancellationType) {
        if (this.status != PaymentStatus.APPROVED
                && this.status != PaymentStatus.CANCEL_FAILED) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_INVALID, "Only approved or cancel failed payment can be canceling.");
        }
        if (cancellationType == null) {
            throw new IllegalArgumentException("Payment cancellation type is required.");
        }
        this.cancellationType = cancellationType;
        if (this.cancellationIdempotencyKey == null) {
            this.cancellationIdempotencyKey = UUID.randomUUID().toString();
        }
        this.status = PaymentStatus.CANCELING;
    }

    public void cancel() {
        if (this.status != PaymentStatus.READY && this.status != PaymentStatus.CANCELING) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_INVALID, "Only ready or canceling payment can be canceled.");
        }
        this.status = PaymentStatus.CANCELED;
    }

    public void cancelFail() {
        if (this.status != PaymentStatus.CANCELING) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_INVALID, "Only canceling payment can fail cancel.");
        }
        this.status = PaymentStatus.CANCEL_FAILED;
    }

    private void validateConfirming() {
        if (this.status != PaymentStatus.CONFIRMING) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_INVALID, "Only confirming payment can be approved.");
        }
    }

    /**
     * 복구 1회 실패를 기록한다. 재시도 카운트를 올리고, 한도 미만이면 백오프 후 재시도하도록
     * {@code nextRecoveryAt}을 세팅하며, 한도에 도달하면 자동 복구 대상에서 이탈시킨다
     * (CANCELING은 CANCEL_FAILED로, 그 외는 사람 개입 대기로).
     */
    /**
     * @return 재시도 상한을 넘겨 자동 복구에서 이탈했으면 true. 사람 개입이 필요한 시점이므로
     *         호출자가 지표·알림에 쓴다.
     */
    public boolean recordRecoveryFailure(int maxAttempts, Duration baseBackoff, Duration maxBackoff, LocalDateTime now) {
        this.recoveryRetryCount++;
        if (this.recoveryRetryCount >= maxAttempts) {
            exitAutoRecovery();
            return true;
        }
        this.nextRecoveryAt = now.plus(backoffDuration(this.recoveryRetryCount, baseBackoff, maxBackoff));
        return false;
    }

    public void resetRecovery() {
        this.recoveryRetryCount = 0;
        this.nextRecoveryAt = null;
        this.manualReviewRequired = false;
    }

    public boolean claimRecovery(String token, LocalDateTime leaseUntil, LocalDateTime now) {
        if (this.manualReviewRequired
                || (this.nextRecoveryAt != null && this.nextRecoveryAt.isAfter(now))
                || (this.recoveryToken != null
                && this.recoveryLeaseUntil != null
                && this.recoveryLeaseUntil.isAfter(now))) {
            return false;
        }
        this.recoveryToken = token;
        this.recoveryLeaseUntil = leaseUntil;
        return true;
    }

    public void validateRecoveryClaim(String token) {
        if (!Objects.equals(this.recoveryToken, token)) {
            throw new PaymentRecoveryClaimLostException("Payment recovery claim is not owned by this worker.");
        }
    }

    public void releaseRecoveryClaim(String token) {
        validateRecoveryClaim(token);
        this.recoveryToken = null;
        this.recoveryLeaseUntil = null;
    }

    private void exitAutoRecovery() {
        this.nextRecoveryAt = null;
        if (this.status == PaymentStatus.CANCELING) {
            // 반복적인 PG 취소 실패 → 수동 운영 처리 상태. 기존 전이 규칙 재사용.
            cancelFail();
            return;
        }
        // CONFIRMING/APPROVED 등 자동 판단 불가 → 사람 개입 대기.
        this.manualReviewRequired = true;
    }

    private Duration backoffDuration(int attempt, Duration base, Duration max) {
        int shift = Math.min(attempt - 1, 30);
        Duration scaled = base.multipliedBy(1L << shift);
        return scaled.compareTo(max) > 0 ? max : scaled;
    }

    private void applyMethodDetails(PaymentMethodDetails methodDetails) {
        if (methodDetails == null) {
            return;
        }
        this.method = methodDetails.method();
        this.cardIssuerCode = methodDetails.cardIssuerCode();
        this.cardAcquirerCode = methodDetails.cardAcquirerCode();
        this.cardNumber = methodDetails.cardNumber();
        this.cardType = methodDetails.cardType();
        this.installmentPlanMonths = methodDetails.installmentPlanMonths();
        this.receiptUrl = methodDetails.receiptUrl();
        this.approvedAt = methodDetails.approvedAt();
        this.easyPayProvider = methodDetails.easyPayProvider();
    }
}
