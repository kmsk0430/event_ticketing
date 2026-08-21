package com.eventticketing.domain.payment;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentTest {

    private static final int MAX_ATTEMPTS = 5;
    private static final Duration BASE = Duration.ofMinutes(1);
    private static final Duration MAX = Duration.ofMinutes(15);
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 7, 11, 10, 0);

    @DisplayName("복구 실패는 재시도 카운트를 올리고 백오프 시각을 지수적으로 늘린다")
    @Test
    void recordRecoveryFailure_incrementsAndBacksOff() {
        Payment payment = cancelingPayment();

        payment.recordRecoveryFailure(MAX_ATTEMPTS, BASE, MAX, NOW);
        assertThat(payment.getRecoveryRetryCount()).isEqualTo(1);
        assertThat(payment.getNextRecoveryAt()).isEqualTo(NOW.plusMinutes(1));

        payment.recordRecoveryFailure(MAX_ATTEMPTS, BASE, MAX, NOW);
        assertThat(payment.getRecoveryRetryCount()).isEqualTo(2);
        assertThat(payment.getNextRecoveryAt()).isEqualTo(NOW.plusMinutes(2));

        payment.recordRecoveryFailure(MAX_ATTEMPTS, BASE, MAX, NOW);
        assertThat(payment.getRecoveryRetryCount()).isEqualTo(3);
        assertThat(payment.getNextRecoveryAt()).isEqualTo(NOW.plusMinutes(4));
    }

    @DisplayName("백오프는 최대치를 넘지 않는다")
    @Test
    void recordRecoveryFailure_backoffCapped() {
        Payment payment = cancelingPayment();

        // 한도를 넉넉히 두고 5회째(2^4=16분)가 상한(15분)으로 잘리는지 확인한다.
        for (int i = 0; i < 5; i++) {
            payment.recordRecoveryFailure(10, BASE, MAX, NOW);
        }

        assertThat(payment.getRecoveryRetryCount()).isEqualTo(5);
        assertThat(payment.getNextRecoveryAt()).isEqualTo(NOW.plus(MAX));
    }

    @DisplayName("CANCELING이 재시도 한도에 도달하면 CANCEL_FAILED로 자동 대상에서 이탈한다")
    @Test
    void recordRecoveryFailure_cancelingReachesLimit_cancelFailed() {
        Payment payment = cancelingPayment();

        for (int i = 0; i < MAX_ATTEMPTS; i++) {
            payment.recordRecoveryFailure(MAX_ATTEMPTS, BASE, MAX, NOW);
        }

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CANCEL_FAILED);
        assertThat(payment.getNextRecoveryAt()).isNull();
        assertThat(payment.isManualReviewRequired()).isFalse();
    }

    @DisplayName("APPROVED가 재시도 한도에 도달하면 상태는 유지하고 사람 개입 대기로 표시한다")
    @Test
    void recordRecoveryFailure_approvedReachesLimit_manualReview() {
        Payment payment = approvedPayment();

        for (int i = 0; i < MAX_ATTEMPTS; i++) {
            payment.recordRecoveryFailure(MAX_ATTEMPTS, BASE, MAX, NOW);
        }

        assertThat(payment.isManualReviewRequired()).isTrue();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(payment.getNextRecoveryAt()).isNull();
    }

    @DisplayName("CONFIRMING이 재시도 한도에 도달하면 사람 개입 대기로 표시한다")
    @Test
    void recordRecoveryFailure_confirmingReachesLimit_manualReview() {
        Payment payment = confirmingPayment();

        for (int i = 0; i < MAX_ATTEMPTS; i++) {
            payment.recordRecoveryFailure(MAX_ATTEMPTS, BASE, MAX, NOW);
        }

        assertThat(payment.isManualReviewRequired()).isTrue();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CONFIRMING);
    }

    @DisplayName("복구 성공 시 재시도 제어 상태를 초기화한다")
    @Test
    void resetRecovery_clearsControlState() {
        Payment payment = approvedPayment();
        payment.recordRecoveryFailure(MAX_ATTEMPTS, BASE, MAX, NOW);

        payment.resetRecovery();

        assertThat(payment.getRecoveryRetryCount()).isZero();
        assertThat(payment.getNextRecoveryAt()).isNull();
        assertThat(payment.isManualReviewRequired()).isFalse();
    }

    @DisplayName("동일한 취소 작업은 CANCEL_FAILED 재개 후에도 최초 멱등키를 유지한다")
    @Test
    void canceling_reentryKeepsIdempotencyKey() {
        Payment payment = approvedPayment();

        payment.canceling(PaymentCancellationType.USER_REFUND);
        String firstKey = payment.getCancellationIdempotencyKey();
        payment.cancelFail();
        payment.canceling(PaymentCancellationType.USER_REFUND);

        assertThat(firstKey).isNotBlank();
        assertThat(payment.getCancellationIdempotencyKey()).isEqualTo(firstKey);
    }

    @DisplayName("활성 복구 lease는 다른 작업자의 claim을 막고 만료 후 인계를 허용한다")
    @Test
    void recoveryClaim_activeLeaseBlocksAndExpiredLeaseAllowsTakeover() {
        Payment payment = cancelingPayment();

        assertThat(payment.claimRecovery("worker-1", NOW.plusSeconds(30), NOW)).isTrue();
        assertThat(payment.claimRecovery("worker-2", NOW.plusSeconds(40), NOW.plusSeconds(1))).isFalse();
        assertThat(payment.claimRecovery("worker-2", NOW.plusSeconds(70), NOW.plusSeconds(31))).isTrue();
        assertThat(payment.getRecoveryToken()).isEqualTo("worker-2");
    }

    @DisplayName("복구 claim은 현재 token 소유자만 해제할 수 있다")
    @Test
    void recoveryClaim_onlyOwnerCanRelease() {
        Payment payment = cancelingPayment();
        payment.claimRecovery("worker-1", NOW.plusSeconds(30), NOW);

        assertThatThrownBy(() -> payment.releaseRecoveryClaim("worker-2"))
                .isInstanceOf(IllegalStateException.class);

        payment.releaseRecoveryClaim("worker-1");
        assertThat(payment.getRecoveryToken()).isNull();
        assertThat(payment.getRecoveryLeaseUntil()).isNull();
    }

    private Payment cancelingPayment() {
        Payment payment = approvedPayment();
        payment.canceling(PaymentCancellationType.USER_REFUND);
        return payment;
    }

    private Payment approvedPayment() {
        Payment payment = confirmingPayment();
        payment.approve("payment-key");
        return payment;
    }

    private Payment confirmingPayment() {
        Payment payment = Payment.ready(1L, 1L, "order-1", 10000L, PaymentProvider.TOSS);
        payment.confirming("payment-key");
        return payment;
    }
}
