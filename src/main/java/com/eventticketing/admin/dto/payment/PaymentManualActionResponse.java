package com.eventticketing.admin.dto.payment;

import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.core.reservation.ReservationStatus;

/**
 * 관리자 수동 개입 결과. 감사 요구사항(처리 전 상태와 결과)을 응답에도 그대로 담는다.
 */
public record PaymentManualActionResponse(
        Long paymentId,
        String action,
        PaymentStatus beforePaymentStatus,
        PaymentStatus afterPaymentStatus,
        ReservationStatus reservationStatus,
        ManualActionOutcome outcome
) {

    public enum ManualActionOutcome {
        // 개입이 끝까지 완료됐다. afterPaymentStatus가 최종 상태를 보여준다.
        COMPLETED,
        // PG 조회가 불명확해 아무 상태도 바꾸지 않았다. 잠시 후 재시도한다.
        PG_UNCERTAIN,
        // PG 작업은 끝났지만 로컬 마무리가 실패했다. 실패 이력을 남겼고 같은 액션을 재실행할 수 있다.
        FINALIZE_FAILED,
        // PG 취소 호출이 실패해 CANCEL_FAILED로 남았다. PG 확인 후 resume-cancel로 재개한다.
        CANCEL_FAILED
    }
}
