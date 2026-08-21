package com.eventticketing.user.controller;

import com.eventticketing.user.service.PaymentConfirmOutcome;
import com.eventticketing.user.service.PaymentRefundOutcome;
import com.eventticketing.user.service.PaymentQueryService;
import com.eventticketing.user.service.PaymentService;
import com.eventticketing.core.payment.PaymentConfirmRequest;
import com.eventticketing.user.dto.payment.PaymentReadyRequest;
import com.eventticketing.user.dto.payment.PaymentReadyResponse;
import com.eventticketing.user.dto.payment.PaymentRefundRequest;
import com.eventticketing.user.dto.payment.PaymentResponse;
import com.eventticketing.user.dto.payment.PaymentSummaryResponse;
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
     * 예약 확정까지 끝나면 200, PG 승인 확인 또는 예약 확정이 진행 중이면 202를 반환한다.
     * 동일 승인 재요청은 PG confirm을 중복 호출하지 않고 기존 상태를 조회·확정한다.
     * 클라이언트는 202에서 예약 상세를 폴링해 RESERVED 전환을 확인한다.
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
    public ResponseEntity<ApiResponse<PaymentResponse>> refund(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestBody @Valid PaymentRefundRequest request
    ) {
        PaymentRefundOutcome outcome = paymentService.refund(principal.memberId(), request.reservationId());
        HttpStatus status = outcome.refundFinalized() ? HttpStatus.OK : HttpStatus.ACCEPTED;
        return ResponseEntity.status(status).body(ApiResponse.of(status, outcome.payment()));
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
