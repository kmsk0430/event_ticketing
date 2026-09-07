package com.eventticketing.admin.controller;

import com.eventticketing.admin.dto.payment.PaymentLedgerEntryResponse;
import com.eventticketing.admin.service.PaymentLedgerQueryService;
import com.eventticketing.core.payment.ledger.PaymentLedgerEntryType;
import com.eventticketing.global.response.ApiResponse;
import com.eventticketing.global.response.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class PaymentLedgerAdminController {

    private final PaymentLedgerQueryService paymentLedgerQueryService;

    @GetMapping("/admin/payment-ledger-entries")
    public ApiResponse<PageResponse<PaymentLedgerEntryResponse>> getEntries(
            @RequestParam(required = false) PaymentLedgerEntryType entryType,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ApiResponse.ok(paymentLedgerQueryService.getEntries(entryType, pageable));
    }
}
