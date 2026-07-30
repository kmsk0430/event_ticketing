package com.eventticketing.domain.payment;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 이 분류가 즉시 confirm 경로와 복구 경로에 따로 있던 탓에, 같은 예외를 한쪽은 즉시 보상 취소로
 * 다른 쪽은 백오프 재시도로 처리했다. 이미 승인(과금)된 결제를 되돌리는 판단이라 기준을 고정한다.
 */
class PaymentFailureClassifierTest {

    @DisplayName("락 경합·타임아웃은 다시 시도하면 해소될 수 있으므로 일시적 실패로 본다")
    @Test
    void isTransient_retryableDataAccessFailures() {
        assertThat(PaymentFailureClassifier.isTransient(new CannotAcquireLockException("lock wait timeout")))
                .isTrue();
        assertThat(PaymentFailureClassifier.isTransient(new PessimisticLockingFailureException("deadlock")))
                .isTrue();
        assertThat(PaymentFailureClassifier.isTransient(new QueryTimeoutException("query timeout")))
                .isTrue();
    }

    @DisplayName("재시도해도 결과가 같은 실패는 영구 실패로 본다")
    @Test
    void isTransient_permanentFailures() {
        // 비즈니스 상태 오류. 예약을 확정할 수 없는 것이 확실하므로 보상 취소 대상이다.
        assertThat(PaymentFailureClassifier.isTransient(new IllegalStateException("Reservation not payable.")))
                .isFalse();
        assertThat(PaymentFailureClassifier.isTransient(new IllegalArgumentException("Reservation not found.")))
                .isFalse();
        // 제약 위반은 같은 요청을 다시 보내도 같은 결과다.
        assertThat(PaymentFailureClassifier.isTransient(new DataIntegrityViolationException("constraint")))
                .isFalse();
    }
}
