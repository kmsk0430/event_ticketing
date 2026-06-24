package com.eventticketing.domain.payment;

public enum PaymentStatus {
    // 결제창 호출 전 서버에 결제 준비 정보가 생성된 상태.
    READY,

    // PG 승인 요청을 시작했고 중복 승인을 막기 위해 잠근 상태.
    CONFIRMING,

    // PG 결제 승인이 성공했고 로컬 예약 확정을 진행할 수 있는 상태.
    APPROVED,

    // PG 승인은 성공했지만 예약/좌석 확정이 실패해 보상 취소가 필요한 상태.
    FULFILLMENT_FAILED,

    // PG 취소를 진행 중이며 취소 목적은 cancellationType으로 구분한다.
    CANCELING,

    // PG 취소와 로컬 후처리가 완료된 상태.
    CANCELED,

    // PG 승인 요청 또는 승인 결과 검증이 실패한 상태.
    CONFIRM_FAILED,

    // PG 취소 호출 자체가 실패해 수동 운영 확인이 필요한 상태.
    CANCEL_FAILED
}
