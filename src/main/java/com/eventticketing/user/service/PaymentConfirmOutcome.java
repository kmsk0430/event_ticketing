package com.eventticketing.user.service;

import com.eventticketing.core.payment.Payment;

import com.eventticketing.user.dto.payment.PaymentResponse;

/**
 * confirm 결과. PG 승인은 끝났지만 예약 확정까지 끝났는지는 별개다.
 *
 * <p>확정이 일시적 DB 오류로 미뤄지면 결제는 APPROVED, 예약은 PAYMENT_PENDING 으로 남고
 * 복구 스케줄러가 이어받는다. 이때 Payment 상태만으로는 확정 완료와 구분되지 않으므로
 * (예약과 좌석만 바뀌고 결제 상태는 그대로다) 확정 여부를 따로 실어 보낸다.
 *
 * @param payment              결제 응답
 * @param reservationFinalized 예약 확정까지 끝났으면 true, 복구 스케줄러로 넘겼으면 false
 */
public record PaymentConfirmOutcome(PaymentResponse payment, boolean reservationFinalized) {

    public static PaymentConfirmOutcome finalized(Payment payment) {
        return new PaymentConfirmOutcome(PaymentResponse.from(payment), true);
    }

    public static PaymentConfirmOutcome pendingRecovery(Payment payment) {
        return new PaymentConfirmOutcome(PaymentResponse.from(payment), false);
    }
}
