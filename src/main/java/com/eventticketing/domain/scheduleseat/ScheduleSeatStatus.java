package com.eventticketing.domain.scheduleseat;

public enum ScheduleSeatStatus {
    // 선택 가능한 좌석.
    AVAILABLE,

    // 예약 HOLD가 잡혀 결제 대기 중인 좌석.
    HOLD,

    // 결제 승인과 예약 확정이 끝난 좌석.
    RESERVED
}
