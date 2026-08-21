package com.eventticketing.domain.payment.failure;

public enum PaymentFailureType {
    // PG 승인 요청 또는 승인 결과 검증 실패.
    CONFIRM_FAILED,

    // PG 승인은 성공했지만 예약/좌석 확정 실패.
    FULFILLMENT_FAILED,

    // PG 취소 요청 실패.
    CANCEL_FAILED,

    // PG timeout/연결 단절로 호출 결과를 확정할 수 없음.
    GATEWAY_UNCERTAIN,

    // 복구 작업 중 조회, 상태 전이, 로컬 후처리 실패.
    RECOVERY_FAILED
}
