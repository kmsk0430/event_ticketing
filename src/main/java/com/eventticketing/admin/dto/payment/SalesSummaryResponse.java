package com.eventticketing.admin.dto.payment;

import java.time.LocalDate;
import java.util.List;

public record SalesSummaryResponse(
        LocalDate from,
        LocalDate to,
        SalesGroupBy groupBy,
        long approvalAmount,
        long refundAmount,
        long netSales,
        long approvalCount,
        long refundCount,
        List<SalesBreakdownResponse> breakdowns
) {
}
