package com.eventticketing.admin.dto.venue;

import com.eventticketing.core.venue.VenueSeatType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 기존 좌석 여러 개를 한 트랜잭션으로 수정한다. 배치 편집기의 드래그 이동·다중 선택 변경이 한 번에 저장되는 경로다.
 * active는 false일 때만 비활성화하며, 다시 활성화하는 경로는 두지 않는다(회차가 참조할 수 있는 좌석의 부활을 막는다).
 */
public record VenueSeatBatchUpdateRequest(
        @NotEmpty(message = "seats is required") List<@Valid Item> seats
) {
    public record Item(
            @NotNull(message = "seatId is required") Long seatId,
            @NotBlank(message = "section is required") String section,
            @NotBlank(message = "rowName is required") String rowName,
            @NotBlank(message = "seatNumber is required") String seatNumber,
            @NotNull(message = "x is required") Integer x,
            @NotNull(message = "y is required") Integer y,
            @NotNull(message = "seatType is required") VenueSeatType seatType,
            Boolean active
    ) {
    }
}
