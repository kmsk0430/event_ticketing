package com.eventticketing.admin.controller;

import com.eventticketing.admin.dto.payment.SalesGroupBy;
import com.eventticketing.admin.dto.payment.SalesSummaryResponse;
import com.eventticketing.admin.service.SalesAggregationService;
import com.eventticketing.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequiredArgsConstructor
public class SalesAdminController {

    private final SalesAggregationService salesAggregationService;

    @GetMapping("/admin/sales-summary")
    public ApiResponse<SalesSummaryResponse> summarize(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "EVENT") SalesGroupBy groupBy
    ) {
        return ApiResponse.ok(salesAggregationService.summarize(from, to, groupBy));
    }
}
