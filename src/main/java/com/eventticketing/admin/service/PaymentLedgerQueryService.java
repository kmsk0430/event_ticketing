package com.eventticketing.admin.service;

import com.eventticketing.admin.dto.payment.PaymentLedgerEntryResponse;
import com.eventticketing.core.payment.ledger.PaymentLedgerEntryRepository;
import com.eventticketing.core.payment.ledger.PaymentLedgerEntryType;
import com.eventticketing.global.response.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PaymentLedgerQueryService {

    private final PaymentLedgerEntryRepository ledgerRepository;

    public PageResponse<PaymentLedgerEntryResponse> getEntries(
            PaymentLedgerEntryType entryType,
            Pageable pageable
    ) {
        var entries = entryType == null
                ? ledgerRepository.findAll(pageable)
                : ledgerRepository.findAllByEntryType(entryType, pageable);
        return PageResponse.from(entries.map(PaymentLedgerEntryResponse::from));
    }
}
