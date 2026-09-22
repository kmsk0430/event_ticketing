package com.eventticketing.admin.service;

import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.global.exception.BusinessException;

import com.eventticketing.admin.dto.payment.SalesBreakdownResponse;
import com.eventticketing.admin.dto.payment.SalesGroupBy;
import com.eventticketing.admin.dto.payment.SalesSummaryResponse;
import com.eventticketing.core.payment.ledger.EventSalesProjection;
import com.eventticketing.core.payment.ledger.PaymentLedgerEntryRepository;
import com.eventticketing.core.payment.ledger.PaymentLedgerEntryType;
import com.eventticketing.core.payment.ledger.PaymentMethodSalesProjection;
import com.eventticketing.core.payment.ledger.SalesTotalProjection;
import com.eventticketing.core.payment.ledger.ScheduleSalesProjection;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SalesAggregationService {

    private final PaymentLedgerEntryRepository ledgerRepository;

    public SalesSummaryResponse summarize(LocalDate from, LocalDate to, SalesGroupBy groupBy) {
        if (from.isAfter(to)) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "from must be before or equal to to.");
        }
        LocalDateTime start = from.atStartOfDay();
        LocalDateTime endExclusive = to.plusDays(1).atStartOfDay();
        SalesTotalProjection total = ledgerRepository.summarize(
                start, endExclusive, PaymentLedgerEntryType.APPROVAL, PaymentLedgerEntryType.REFUND);
        long approvalAmount = zero(total.getApprovalAmount());
        long refundAmount = zero(total.getRefundAmount());

        return new SalesSummaryResponse(
                from,
                to,
                groupBy,
                approvalAmount,
                refundAmount,
                approvalAmount - refundAmount,
                zero(total.getApprovalCount()),
                zero(total.getRefundCount()),
                breakdowns(groupBy, start, endExclusive)
        );
    }

    private List<SalesBreakdownResponse> breakdowns(
            SalesGroupBy groupBy,
            LocalDateTime from,
            LocalDateTime toExclusive
    ) {
        return switch (groupBy) {
            case EVENT -> ledgerRepository.summarizeByEvent(
                            from, toExclusive, PaymentLedgerEntryType.APPROVAL, PaymentLedgerEntryType.REFUND)
                    .stream().map(this::eventBreakdown).toList();
            case SCHEDULE -> ledgerRepository.summarizeBySchedule(
                            from, toExclusive, PaymentLedgerEntryType.APPROVAL, PaymentLedgerEntryType.REFUND)
                    .stream().map(this::scheduleBreakdown).toList();
            case PAYMENT_METHOD -> ledgerRepository.summarizeByPaymentMethod(
                            from, toExclusive, PaymentLedgerEntryType.APPROVAL, PaymentLedgerEntryType.REFUND)
                    .stream().map(this::paymentMethodBreakdown).toList();
        };
    }

    private SalesBreakdownResponse eventBreakdown(EventSalesProjection row) {
        return SalesBreakdownResponse.of(
                "event:" + row.getEventId(), row.getEventTitle(), row.getEventId(), null, null, null, null,
                row.getApprovalAmount(), row.getRefundAmount(), row.getApprovalCount(), row.getRefundCount());
    }

    private SalesBreakdownResponse scheduleBreakdown(ScheduleSalesProjection row) {
        return SalesBreakdownResponse.of(
                "schedule:" + row.getScheduleId(), row.getEventTitle(), row.getEventId(), row.getScheduleId(),
                row.getStartsAt(), null, null, row.getApprovalAmount(), row.getRefundAmount(),
                row.getApprovalCount(), row.getRefundCount());
    }

    private SalesBreakdownResponse paymentMethodBreakdown(PaymentMethodSalesProjection row) {
        String provider = row.getProvider().name();
        return SalesBreakdownResponse.of(
                "method:" + provider + ":" + row.getPaymentMethod(), provider + " · " + row.getPaymentMethod(),
                null, null, null, provider, row.getPaymentMethod(), row.getApprovalAmount(), row.getRefundAmount(),
                row.getApprovalCount(), row.getRefundCount());
    }

    private long zero(Long value) {
        return value == null ? 0L : value;
    }
}
