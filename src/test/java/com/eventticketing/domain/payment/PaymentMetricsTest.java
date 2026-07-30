package com.eventticketing.domain.payment;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 지표 이름과 태그는 대시보드·알림이 그대로 참조하므로, 바뀌면 조용히 관측이 끊긴다.
 * 이름을 테스트로 고정해 둔다.
 */
class PaymentMetricsTest {

    private MeterRegistry meterRegistry;
    private PaymentMetrics paymentMetrics;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        paymentMetrics = new PaymentMetrics(meterRegistry);
    }

    @DisplayName("아직 한 번도 일어나지 않은 사건도 0으로 노출된다")
    @Test
    void countersAreRegisteredUpfront() {
        // 시계열이 없으면 대시보드는 "데이터 없음"이 되고 rate() 알림도 걸리지 않는다.
        assertThat(count("payment.confirm", "outcome", "finalized")).isZero();
        assertThat(count("payment.confirm", "outcome", "pending_recovery")).isZero();
        assertThat(count("payment.compensation", "trigger", "confirm")).isZero();
        assertThat(count("payment.compensation", "trigger", "recovery")).isZero();
        assertThat(count("payment.recovery", "status", "APPROVED", "outcome", "failed")).isZero();
        assertThat(count("payment.manual.review", "status", "CANCELING")).isZero();
        assertThat(meterRegistry.counter("payment.finalize.retry").count()).isZero();
        assertThat(meterRegistry.getMeters()).isNotEmpty();
    }

    @DisplayName("확정 완료와 확정 지연을 같은 지표의 다른 태그로 구분한다")
    @Test
    void confirmOutcomeIsTagged() {
        paymentMetrics.confirmFinalized();
        paymentMetrics.confirmFinalized();
        paymentMetrics.confirmPendingRecovery();

        assertThat(count("payment.confirm", "outcome", "finalized")).isEqualTo(2);
        assertThat(count("payment.confirm", "outcome", "pending_recovery")).isEqualTo(1);
    }

    @DisplayName("보상 취소는 어느 경로에서 일어났는지 태그로 구분한다")
    @Test
    void compensationIsTaggedByTrigger() {
        paymentMetrics.compensated("confirm");
        paymentMetrics.compensated("recovery");
        paymentMetrics.compensated("recovery");

        assertThat(count("payment.compensation", "trigger", "confirm")).isEqualTo(1);
        assertThat(count("payment.compensation", "trigger", "recovery")).isEqualTo(2);
    }

    @DisplayName("복구 결과는 대상 상태와 성공 여부로 나눠 센다")
    @Test
    void recoveryIsTaggedByStatusAndOutcome() {
        paymentMetrics.recovered(PaymentStatus.APPROVED);
        paymentMetrics.recoveryFailed(PaymentStatus.CANCELING);

        assertThat(count("payment.recovery", "status", "APPROVED", "outcome", "recovered")).isEqualTo(1);
        assertThat(count("payment.recovery", "status", "CANCELING", "outcome", "failed")).isEqualTo(1);
    }

    @DisplayName("자동 복구 이탈은 사람 개입 알림 지점이므로 따로 센다")
    @Test
    void exitedAutoRecoveryIsCounted() {
        paymentMetrics.exitedAutoRecovery(PaymentStatus.APPROVED);

        assertThat(count("payment.manual.review", "status", "APPROVED")).isEqualTo(1);
    }

    @DisplayName("확정 즉시 재시도 횟수를 센다")
    @Test
    void finalizeRetryIsCounted() {
        paymentMetrics.finalizeRetried();
        paymentMetrics.finalizeRetried();

        assertThat(meterRegistry.counter("payment.finalize.retry").count()).isEqualTo(2);
    }

    private double count(String name, String... tags) {
        return meterRegistry.counter(name, tags).count();
    }
}
