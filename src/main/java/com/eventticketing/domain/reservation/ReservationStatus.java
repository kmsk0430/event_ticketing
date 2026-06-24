package com.eventticketing.domain.reservation;

public enum ReservationStatus {
    // 좌석을 임시 선점했고 결제 가능 시간이 남아 있는 상태.
    HOLD,

    // PG 승인 처리 중이라 예약 만료 스케줄러가 건드리면 안 되는 상태.
    PAYMENT_PENDING,

    // 결제 승인과 좌석 확정이 완료된 상태.
    RESERVED,

    // 선점 시간이 지나 예약과 좌석이 자동 해제된 상태.
    EXPIRED,

    // 결제 전 사용자가 선점 예약을 취소한 상태.
    CANCELED,

    // 결제 후 환불이 완료되어 좌석이 다시 열린 상태.
    REFUNDED
}
