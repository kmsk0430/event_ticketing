package com.eventticketing.core.payment;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PaymentLedgerEntryRepository extends JpaRepository<PaymentLedgerEntry, Long> {

    Optional<PaymentLedgerEntry> findByPaymentIdAndEntryType(Long paymentId, PaymentLedgerEntryType entryType);

    Page<PaymentLedgerEntry> findAllByEntryType(PaymentLedgerEntryType entryType, Pageable pageable);
}
