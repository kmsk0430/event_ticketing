package com.eventticketing.admin.dto.payment;

import com.eventticketing.core.payment.PaymentCancellationType;
import com.eventticketing.core.payment.ledger.PaymentLedgerEntry;
import com.eventticketing.core.payment.ledger.PaymentLedgerEntryType;
import com.eventticketing.core.payment.PaymentProvider;

import java.time.LocalDateTime;

public record PaymentLedgerEntryResponse(
        Long id,
        Long paymentId,
        Long reservationId,
        Long memberId,
        PaymentLedgerEntryType entryType,
        Long amount,
        PaymentProvider provider,
        String orderId,
        String paymentKey,
        String method,
        PaymentCancellationType cancellationType,
        String operationKey,
        LocalDateTime createdAt
) {
    public static PaymentLedgerEntryResponse from(PaymentLedgerEntry entry) {
        return new PaymentLedgerEntryResponse(
                entry.getId(),
                entry.getPaymentId(),
                entry.getReservationId(),
                entry.getMemberId(),
                entry.getEntryType(),
                entry.getAmount(),
                entry.getProvider(),
                entry.getOrderId(),
                entry.getPaymentKey(),
                entry.getMethod(),
                entry.getCancellationType(),
                entry.getOperationKey(),
                entry.getCreatedAt()
        );
    }
}
