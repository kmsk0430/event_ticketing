package com.eventticketing.core.payment.ledger;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import com.eventticketing.core.payment.Payment;

@Component
@RequiredArgsConstructor
public class PaymentLedgerRecorder {

    private final PaymentLedgerEntryRepository ledgerRepository;

    public PaymentLedgerEntry recordApproval(Payment payment) {
        return record(payment, PaymentLedgerEntryType.APPROVAL, PaymentLedgerEntry.approval(payment));
    }

    public PaymentLedgerEntry recordRefund(Payment payment) {
        return record(payment, PaymentLedgerEntryType.REFUND, PaymentLedgerEntry.refund(payment));
    }

    private PaymentLedgerEntry record(
            Payment payment,
            PaymentLedgerEntryType entryType,
            PaymentLedgerEntry newEntry
    ) {
        return ledgerRepository.findByPaymentIdAndEntryType(payment.getId(), entryType)
                .orElseGet(() -> ledgerRepository.save(newEntry));
    }
}
