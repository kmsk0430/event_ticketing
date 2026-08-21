package com.eventticketing.admin.dto.venue;

import com.eventticketing.core.venue.VenueSeatType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;

@Builder
public record VenueSeatBulkCreateRequest(
        @NotBlank(message = "section is required") String section,
        @NotBlank(message = "rowName is required") String rowName,
        @NotNull(message = "startNumber is required") @Min(value = 1, message = "startNumber must be greater than 0") Integer startNumber,
        @NotNull(message = "endNumber is required") @Min(value = 1, message = "endNumber must be greater than 0") Integer endNumber,
        @NotNull(message = "startX is required") Integer startX,
        @NotNull(message = "startY is required") Integer startY,
        @NotNull(message = "gapX is required") Integer gapX,
        @NotNull(message = "seatType is required") VenueSeatType seatType
) {
}
