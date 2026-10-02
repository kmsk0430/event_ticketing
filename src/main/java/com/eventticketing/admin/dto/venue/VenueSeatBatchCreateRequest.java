package com.eventticketing.admin.dto.venue;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/**
 * 좌석 목록을 한 트랜잭션으로 생성한다. 하나라도 실패하면 전부 롤백된다.
 * 배치 모양(그리드·구역·부채꼴)은 프론트가 계산하고 서버는 목록 검증과 저장만 맡는다(docs/admin-seat-layout-design.md 결정 1·2).
 */
public record VenueSeatBatchCreateRequest(
        @NotEmpty(message = "seats is required") List<@Valid VenueSeatCreateRequest> seats
) {
}
