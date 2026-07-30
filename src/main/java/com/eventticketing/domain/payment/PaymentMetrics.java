package com.eventticketing.domain.payment;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * PG 승인 이후 결제가 어떻게 마무리됐는지 세는 지표.
 *
 * <p>승인 자체는 성공했는데 예약 확정이 미뤄지거나 보상 취소로 끝나는 경우는 로그와 `payment_failure`
 * 이력으로만 확인할 수 있었다. 건별 조회는 되지만 "지금 얼마나 자주 일어나는가"를 볼 수 없어
 * 이상 징후를 알아채기 어려웠다. Prometheus로 추세를 보고 알림을 걸 수 있게 만든다.
 *
 * <p>지표 이름을 이 클래스에만 둔다. 대시보드와 알림이 이름에 의존하므로 호출부에 흩어지면
 * 바꾸기 어려워진다.
 */
@Component
public class PaymentMetrics {

    private static final String CONFIRM = "payment.confirm";
    private static final String FINALIZE_RETRY = "payment.finalize.retry";
    private static final String COMPENSATION = "payment.compensation";
    private static final String RECOVERY = "payment.recovery";
    private static final String MANUAL_REVIEW = "payment.manual.review";

    // 복구 스케줄러가 다루는 상태. 지표를 미리 등록할 때 쓴다.
    private static final List<PaymentStatus> RECOVERY_TARGET_STATUSES =
            List.of(PaymentStatus.CONFIRMING, PaymentStatus.APPROVED, PaymentStatus.CANCELING);

    private final MeterRegistry meterRegistry;

    public PaymentMetrics(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
        registerUpfront();
    }

    /**
     * 카운터는 처음 증가할 때 등록되므로, 아직 한 번도 일어나지 않은 사건은 시계열 자체가 없다.
     * 그러면 대시보드는 "데이터 없음"으로 뜨고 `rate()` 기반 알림도 걸리지 않는다.
     * "0건"과 "관측 안 됨"을 구분할 수 있게 기동 시 0으로 등록해 둔다.
     */
    private void registerUpfront() {
        counter(CONFIRM, "outcome", "finalized");
        counter(CONFIRM, "outcome", "pending_recovery");
        counter(FINALIZE_RETRY);
        counter(COMPENSATION, "trigger", "confirm");
        counter(COMPENSATION, "trigger", "recovery");

        for (PaymentStatus status : RECOVERY_TARGET_STATUSES) {
            counter(RECOVERY, "status", status.name(), "outcome", "recovered");
            counter(RECOVERY, "status", status.name(), "outcome", "failed");
            counter(MANUAL_REVIEW, "status", status.name());
        }
    }

    /** PG 승인과 예약 확정이 모두 끝났다. */
    public void confirmFinalized() {
        counter(CONFIRM, "outcome", "finalized").increment();
    }

    /**
     * PG 승인은 끝났지만 예약 확정이 일시적 실패로 미뤄져 복구 스케줄러에 넘겼다.
     * 이 값이 늘면 좌석 경합이나 DB 부하를 의심한다.
     */
    public void confirmPendingRecovery() {
        counter(CONFIRM, "outcome", "pending_recovery").increment();
    }

    /** 예약 확정을 즉시 재시도했다. pendingRecovery 로 넘어가기 전 완충 구간이다. */
    public void finalizeRetried() {
        counter(FINALIZE_RETRY).increment();
    }

    /**
     * 예약 확정이 영구 실패로 판정돼 승인된 결제를 되돌렸다. 사용자 돈이 오간 건이므로
     * 평소에는 0에 가까워야 하고, 늘어나면 원인을 봐야 한다.
     *
     * @param trigger 어느 경로에서 보상했는지 (`confirm` 즉시 경로 / `recovery` 스케줄러)
     */
    public void compensated(String trigger) {
        counter(COMPENSATION, "trigger", trigger).increment();
    }

    /** 복구 스케줄러가 한 건을 마무리했다. */
    public void recovered(PaymentStatus status) {
        counter(RECOVERY, "status", status.name(), "outcome", "recovered").increment();
    }

    /** 복구 스케줄러가 한 건에 실패해 백오프로 넘겼다. */
    public void recoveryFailed(PaymentStatus status) {
        counter(RECOVERY, "status", status.name(), "outcome", "failed").increment();
    }

    /**
     * 재시도 상한을 넘겨 자동 처리에서 빠졌다. 사람이 봐야 하는 건이므로 알림을 걸 지점이다.
     * (`CANCELING`은 `CANCEL_FAILED`로, 나머지는 `manualReviewRequired`로 이탈한다)
     */
    public void exitedAutoRecovery(PaymentStatus status) {
        counter(MANUAL_REVIEW, "status", status.name()).increment();
    }

    private Counter counter(String name, String... tags) {
        return meterRegistry.counter(name, tags);
    }
}
