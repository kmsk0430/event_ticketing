package com.eventticketing.admin.dto.scheduleseat;

/**
 * 구역 일괄 가격 변경 결과. AVAILABLE이 아닌 좌석은 건드리지 않으므로
 * 변경/건너뜀 수를 함께 돌려줘 운영자가 미적용 좌석의 존재를 알 수 있게 한다.
 */
public record SectionPriceUpdateResponse(
        Long scheduleId,
        String section,
        Long price,
        long updatedCount,
        long skippedCount
) {
}
