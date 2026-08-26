package com.eventticketing.admin.controller;

import com.eventticketing.admin.dto.payment.PaymentGatewayComparisonResponse;
import com.eventticketing.admin.service.PaymentRecoveryQueryService;
import com.eventticketing.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class PaymentReconciliationController {

    private final PaymentRecoveryQueryService paymentRecoveryQueryService;

    @GetMapping("/admin/payments/{paymentId}/reconciliation")
    public ApiResponse<PaymentGatewayComparisonResponse> reconcile(@PathVariable Long paymentId) {
        return ApiResponse.ok(paymentRecoveryQueryService.reconcile(paymentId));
    }
}
