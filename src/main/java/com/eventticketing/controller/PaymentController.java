package com.eventticketing.controller;

import com.eventticketing.domain.payment.PaymentConfirmOutcome;
import com.eventticketing.domain.payment.PaymentQueryService;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
    private final PaymentQueryService paymentQueryService;

    @PostMapping("/payments/toss/ready")
    public ApiResponse<PaymentReadyResponse> ready(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestBody @Valid PaymentReadyRequest request
    ) {
        return ApiResponse.ok(paymentService.ready(principal.memberId(), request));
    }

    /**
     * 예약 확정까지 끝나면 200, 일시적 DB 오류로 확정이 미뤄져 복구 스케줄러가 이어받으면 202를 반환한다.
     * 202는 "결제는 승인됐고 예약 확정은 진행 중"이라는 뜻이므로, 클라이언트는 예약 상세를 폴링해
     * RESERVED 전환을 확인한다. 응답 본문 형식은 두 경우 모두 동일하다.
     */
    @PostMapping("/payments/toss/confirm")
    public ResponseEntity<ApiResponse<PaymentResponse>> confirm(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestBody @Valid PaymentConfirmRequest request
    ) {
        PaymentConfirmOutcome outcome = paymentService.confirm(principal.memberId(), request);
        HttpStatus status = outcome.reservationFinalized() ? HttpStatus.OK : HttpStatus.ACCEPTED;

        return ResponseEntity.status(status).body(ApiResponse.of(status, outcome.payment()));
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
        return ApiResponse.ok(paymentQueryService.getMyPayments(principal.memberId(), pageable));
    }

    @GetMapping("/payments/{paymentId}")
    public ApiResponse<PaymentResponse> getPayment(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PathVariable Long paymentId
    ) {
        return ApiResponse.ok(paymentQueryService.getPayment(principal.memberId(), paymentId));
    }
}
