package com.eventticketing.admin.dto.venue;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/**
 * 공연장 좌석 일괄 삭제. 회차 좌석은 생성 시 복사된 별도 행이라 공연장 좌석을 지워도 기존 회차와 사용자 화면에 영향이 없다.
 * 삭제 뒤 같은 (구역·열·번호)를 다시 만들 수 있다. 다음에 만드는 회차부터 빠진다.
 */
public record VenueSeatBatchDeleteRequest(
        @NotEmpty(message = "seatIds is required") List<Long> seatIds
) {
}
