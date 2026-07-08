package com.eventticketing.controller;

import com.eventticketing.domain.payment.PaymentService;
import com.eventticketing.dto.payment.PaymentConfirmRequest;
import com.eventticketing.dto.payment.PaymentReadyRequest;
import com.eventticketing.dto.payment.PaymentReadyResponse;
import com.eventticketing.dto.payment.PaymentRefundRequest;
import com.eventticketing.dto.payment.PaymentResponse;
import com.eventticketing.dto.payment.PaymentSummaryResponse;
import com.eventticketing.global.config.security.jwt.MemberPrincipal;
import com.eventticketing.global.response.ApiResponse;
import com.eventticketing.global.response.PageResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    @PostMapping("/payments/toss/ready")
    public ApiResponse<PaymentReadyResponse> ready(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestBody @Valid PaymentReadyRequest request
    ) {
        return ApiResponse.ok(paymentService.ready(principal.memberId(), request));
    }

    @PostMapping("/payments/toss/confirm")
    public ApiResponse<PaymentResponse> confirm(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestBody @Valid PaymentConfirmRequest request
    ) {
        return ApiResponse.ok(paymentService.confirm(principal.memberId(), request));
    }

    @PostMapping("/payments/toss/refund")
    public ApiResponse<PaymentResponse> refund(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestBody @Valid PaymentRefundRequest request
    ) {
        return ApiResponse.ok(paymentService.refund(principal.memberId(), request.reservationId()));
    }

    @GetMapping("/payments/me")
    public ApiResponse<PageResponse<PaymentSummaryResponse>> getMyPayments(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ApiResponse.ok(paymentService.getMyPayments(principal.memberId(), pageable));
    }

    @GetMapping("/payments/{paymentId}")
    public ApiResponse<PaymentResponse> getPayment(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PathVariable Long paymentId
    ) {
        return ApiResponse.ok(paymentService.getPayment(principal.memberId(), paymentId));
    }
}
