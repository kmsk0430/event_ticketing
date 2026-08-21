package com.eventticketing.domain.payment.recovery;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
@RequiredArgsConstructor
public class PaymentRecoveryScheduler {

    private static final Logger log = LoggerFactory.getLogger(PaymentRecoveryScheduler.class);

    // CONFIRMING은 PG 승인 요청 결과가 불명확할 수 있으므로, 일반 복구보다 더 긴 여유를 둔다.
    private static final Duration STUCK_CONFIRMING_MIN_AGE = Duration.ofMinutes(10);
    // CANCELING/APPROVED 상태가 이보다 오래 지속되면 정상 흐름이 끝나지 못한 것으로 보고 복구 대상에 넣는다.
    // (정상 환불/예약 확정은 초 단위로 끝나므로, 진행 중인 작업을 잘못 건드리지 않게 여유를 둔다.)
    private static final Duration STUCK_CANCELING_MIN_AGE = Duration.ofMinutes(1);
    private static final Duration STUCK_APPROVED_MIN_AGE = Duration.ofMinutes(1);
    private static final Duration STUCK_FULFILLMENT_FAILED_MIN_AGE = Duration.ofMinutes(1);

    private final PaymentRecoveryService paymentRecoveryService;

    @Scheduled(fixedDelay = 60000)
    public void recover() {
        try {
            paymentRecoveryService.recoverStuckConfirmings(STUCK_CONFIRMING_MIN_AGE);
            paymentRecoveryService.recoverStuckApprovals(STUCK_APPROVED_MIN_AGE);
            paymentRecoveryService.recoverStuckFulfillmentFailures(STUCK_FULFILLMENT_FAILED_MIN_AGE);
            paymentRecoveryService.recoverStuckCancelations(STUCK_CANCELING_MIN_AGE);
        } catch (RuntimeException exception) {
            // 워크리스트 조회 등 배치 단위 실패가 스케줄러 스레드를 죽이지 않도록 격리한다.
            log.warn("Payment recovery run failed.", exception);
        }
    }
}
