package com.eventticketing.domain.payment.recovery;

import com.eventticketing.domain.payment.Payment;
import com.eventticketing.domain.payment.PaymentCancellationType;
import com.eventticketing.domain.payment.PaymentRepository;
import com.eventticketing.domain.payment.PaymentStatus;
import com.eventticketing.domain.payment.gateway.PaymentGateway;
import com.eventticketing.domain.reservation.ReservationService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * CANCELING에 멈춘 결제를 마무리하는 복구 로직. 스케줄러(자동)와 운영 API(수동) 양쪽에서 호출한다.
 *
 * <p>CANCELING은 PG 취소 진행 상태일 뿐 취소 목적을 설명하지 못한다. 사용자 환불과 예약 확정 실패
 * 보상 취소는 PG 취소는 같지만 로컬 예약/좌석 후처리가 다르므로, {@code cancellationType}을 기준으로
 * 목적별 마무리 로직을 분기한다.
 *
 * <p>반대로 PG 취소 호출 "자체"가 실패한 건은 CANCEL_FAILED로 남는데, 이는 반복적인 PG 실패를
 * 의미하므로 자동 재시도 대상에서 의도적으로 제외한다(수동 운영 처리 영역). 자세한 보류 사유와 재검토
 * 시점은 AGENTS.md "보류된 결정"과 docs/todo.md 후속 과제를 참조한다.
 *
 * <p>주의: CANCELING은 gateway.cancel "이전"에 찍히므로 PG 취소가 실제로 됐는지 알 수 없다.
 * 그래서 gateway.cancel을 멱등으로 재호출한 뒤 마무리한다. 이미 취소된 건을 게이트웨이가 멱등하게
 * 처리한다고 가정하므로, 실 Toss 연동 시에는 Idempotency-Key와 "이미 취소됨" 응답 처리가 추가로 필요하다.
 */
@Service
@RequiredArgsConstructor
public class PaymentRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(PaymentRecoveryService.class);

    private static final int RECOVERY_BATCH_SIZE = 100;
    private static final String RECOVERY_CANCEL_REASON = "Payment cancellation recovery.";

    private final PaymentRepository paymentRepository;
    private final PaymentGateway paymentGateway;
    private final ReservationService reservationService;

    /**
     * @param minAge 이보다 오래 CANCELING에 머문 건만 처리한다. 진행 중인 정상 환불을 잘못 건드리지
     *               않도록 스케줄러와 운영 API 모두 양수 값을 권장한다.
     */
    public PaymentRecoveryResult recoverStuckCancelations(Duration minAge) {
        LocalDateTime cutoff = LocalDateTime.now().minus(minAge);
        List<Payment> stuck = paymentRepository.findByStatusAndUpdatedAtBeforeOrderByUpdatedAtAsc(
                PaymentStatus.CANCELING,
                cutoff,
                PageRequest.of(0, RECOVERY_BATCH_SIZE)
        );

        int recovered = 0;
        int failed = 0;
        for (Payment payment : stuck) {
            try {
                paymentGateway.cancel(payment.getPaymentKey(), RECOVERY_CANCEL_REASON);
                finalizeByCancellationType(payment);
                recovered++;
            } catch (RuntimeException exception) {
                // 한 건 실패가 배치 전체를 막지 않도록 격리한다. 상태는 CANCELING으로 남아 다음 실행에서 다시 시도된다.
                log.warn("Failed to recover canceling payment {} (reservation {}).",
                        payment.getId(), payment.getReservationId(), exception);
                failed++;
            }
        }

        return new PaymentRecoveryResult(stuck.size(), recovered, failed);
    }

    private void finalizeByCancellationType(Payment payment) {
        if (payment.getCancellationType() == PaymentCancellationType.USER_REFUND) {
            reservationService.finalizeRefund(payment.getId());
            return;
        }
        if (payment.getCancellationType() == PaymentCancellationType.FULFILLMENT_COMPENSATION) {
            reservationService.finalizeFulfillmentCompensation(payment.getId());
            return;
        }
        throw new IllegalStateException("Payment cancellation type is required.");
    }
}
