package com.eventticketing.admin.dto.payment;

import java.time.LocalDateTime;

public record SalesBreakdownResponse(
        String key,
        String label,
        Long eventId,
        Long scheduleId,
        LocalDateTime startsAt,
        String provider,
        String paymentMethod,
        long approvalAmount,
        long refundAmount,
        long netSales,
        long approvalCount,
        long refundCount
) {
    public static SalesBreakdownResponse of(
            String key,
            String label,
            Long eventId,
            Long scheduleId,
            LocalDateTime startsAt,
            String provider,
            String paymentMethod,
            Long approvalAmount,
            Long refundAmount,
            Long approvalCount,
            Long refundCount
    ) {
        long approvals = zero(approvalAmount);
        long refunds = zero(refundAmount);
        return new SalesBreakdownResponse(
                key, label, eventId, scheduleId, startsAt, provider, paymentMethod,
                approvals, refunds, approvals - refunds, zero(approvalCount), zero(refundCount)
        );
    }

    private static long zero(Long value) {
        return value == null ? 0L : value;
    }
}
