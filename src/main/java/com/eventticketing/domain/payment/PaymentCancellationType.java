package com.eventticketing.domain.payment;

public enum PaymentCancellationType {
    // 사용자가 결제 완료 예약을 환불 요청해 PG 취소를 진행하는 경우.
    USER_REFUND,

    // PG 승인은 성공했지만 예약/좌석 확정이 실패해 결제를 되돌리는 보상 취소.
    FULFILLMENT_COMPENSATION
}
