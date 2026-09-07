package com.eventticketing.admin.controller;

import com.eventticketing.admin.dto.payment.PaymentManualActionResponse;
import com.eventticketing.admin.dto.payment.PaymentManualRefundRequest;
import com.eventticketing.admin.service.AdminAuditService;
import com.eventticketing.admin.service.PaymentManualActionService;
import com.eventticketing.admin.service.PaymentRecoveryQueryService;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.core.payment.recovery.PaymentRecoveryResult;
import com.eventticketing.core.payment.recovery.PaymentRecoveryService;
import com.eventticketing.admin.dto.payment.PaymentFailureResponse;
import com.eventticketing.admin.dto.payment.PaymentGatewayComparisonResponse;
import com.eventticketing.admin.dto.payment.PaymentRecoveryTargetResponse;
import com.eventticketing.global.response.ApiResponse;
import com.eventticketing.global.response.PageResponse;
import com.eventticketing.global.config.security.jwt.MemberPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * 결제 복구를 수동으로 실행하고 복구 대상·실패 이력을 조회하는 관리자 운영 API.
 * 자동 복구 스케줄러와 별개로, 운영자가 상태를 확인하거나 스케줄러를 기다리지 않고 즉시 실행할 때 쓴다.
 *
 * <p>{@code minAgeSeconds} 기본값(30초)은 정상 환불이 진행 중인 CANCELING 건을 잡아 PG 취소를 중복
 * 호출하는 레이스를 막기 위한 안전장치다. 테스트 등에서 즉시 처리하려면 0을 넘길 수 있으나, 진행 중
 * 환불과의 충돌 가능성을 감수해야 한다.
 */
@RestController
@RequestMapping("/admin/payments/recovery")
@RequiredArgsConstructor
public class PaymentRecoveryController {

    private final PaymentRecoveryService paymentRecoveryService;
    private final AdminAuditService adminAuditService;
    private final PaymentRecoveryQueryService paymentRecoveryQueryService;
    private final PaymentManualActionService paymentManualActionService;

    @PostMapping("/cancelations")
    public ApiResponse<PaymentRecoveryResult> recoverCancelations(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestParam(name = "minAgeSeconds", defaultValue = "30")
            @Min(value = 0, message = "minAgeSeconds must be zero or positive") long minAgeSeconds
    ) {
        PaymentRecoveryResult result = paymentRecoveryService
                .recoverStuckCancelations(Duration.ofSeconds(minAgeSeconds));
        adminAuditService.recordPaymentRecovery(
                principal.memberId(),
                "minAgeSeconds=%d,scanned=%d,recovered=%d,failed=%d,claimLost=%d".formatted(
                        minAgeSeconds, result.scanned(), result.recovered(), result.failed(), result.claimLost())
        );
        return ApiResponse.ok(result);
    }

    @PostMapping("/{paymentId}/resume-cancel")
    public ApiResponse<PaymentRecoveryResult> resumeCancelFailed(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PathVariable Long paymentId
    ) {
        PaymentRecoveryResult result = paymentRecoveryService.resumeCancelFailed(paymentId);
        adminAuditService.recordPaymentRecovery(
                principal.memberId(),
                "paymentId=%d,action=resume-cancel,recovered=%d,failed=%d".formatted(
                        paymentId, result.recovered(), result.failed())
        );
        return ApiResponse.ok(result);
    }

    @GetMapping("/targets")
    public ApiResponse<PageResponse<PaymentRecoveryTargetResponse>> getRecoveryTargets(
            @RequestParam PaymentStatus status,
            @RequestParam(name = "minAgeSeconds", defaultValue = "60")
            @Min(value = 0, message = "minAgeSeconds must be zero or positive") long minAgeSeconds,
            @PageableDefault(size = 20, sort = "updatedAt", direction = Sort.Direction.ASC) Pageable pageable
    ) {
        return ApiResponse.ok(paymentRecoveryQueryService.getStuckPayments(
                status,
                Duration.ofSeconds(minAgeSeconds),
                pageable
        ));
    }

    @GetMapping("/failures")
    public ApiResponse<PageResponse<PaymentFailureResponse>> getFailures(
            @RequestParam(required = false) Boolean resolved,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ApiResponse.ok(paymentRecoveryQueryService.getFailures(resolved, pageable));
    }

    /**
     * 수동 검토 CONFIRMING 결제를 PG 조회 결과 기준으로 종결한다.
     */
    @PostMapping("/{paymentId}/sync-confirming")
    public ApiResponse<PaymentManualActionResponse> syncConfirming(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PathVariable Long paymentId
    ) {
        PaymentManualActionResponse result = paymentManualActionService.syncConfirming(paymentId);
        adminAuditService.recordPaymentRecovery(principal.memberId(), manualActionDetails(result, null));
        return ApiResponse.ok(result);
    }

    /**
     * 수동 검토 APPROVED 결제의 예약 확정을 재시도한다.
     */
    @PostMapping("/{paymentId}/retry-finalize")
    public ApiResponse<PaymentManualActionResponse> retryFinalize(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PathVariable Long paymentId
    ) {
        PaymentManualActionResponse result = paymentManualActionService.retryFinalize(paymentId);
        adminAuditService.recordPaymentRecovery(principal.memberId(), manualActionDetails(result, null));
        return ApiResponse.ok(result);
    }

    /**
     * 예약 확정이 불가능하다고 판단한 수동 검토 결제를 최종 수동 환불(보상 취소)로 종결한다.
     * 사유는 필수이며 처리 전 상태·결과와 함께 감사 로그로 남는다.
     */
    @PostMapping("/{paymentId}/manual-refund")
    public ApiResponse<PaymentManualActionResponse> manualRefund(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PathVariable Long paymentId,
            @RequestBody @Valid PaymentManualRefundRequest request
    ) {
        PaymentManualActionResponse result = paymentManualActionService.manualRefund(paymentId);
        adminAuditService.recordPaymentRecovery(
                principal.memberId(), manualActionDetails(result, request.reason()));
        return ApiResponse.ok(result);
    }

    private String manualActionDetails(PaymentManualActionResponse result, String reason) {
        String details = "paymentId=%d,action=%s,before=%s,after=%s,outcome=%s".formatted(
                result.paymentId(),
                result.action(),
                result.beforePaymentStatus(),
                result.afterPaymentStatus(),
                result.outcome());
        return reason == null ? details : details + ",reason=" + reason;
    }

    @GetMapping("/manual-reviews")
    public ApiResponse<PageResponse<PaymentRecoveryTargetResponse>> getManualReviews(
            @PageableDefault(size = 20, sort = "updatedAt", direction = Sort.Direction.ASC) Pageable pageable
    ) {
        return ApiResponse.ok(paymentRecoveryQueryService.getManualReviewPayments(pageable));
    }

    /**
     * 수동 검토 대상(manualReviewRequired 또는 CANCEL_FAILED) 결제 한 건의 로컬 상태와 PG 조회
     * 결과를 대조한다. 조회 전용이라 상태를 바꾸지 않으며, PG 조회 실패도 오류가 아니라
     * {@code lookupOutcome}으로 응답해 로컬 상태는 항상 확인할 수 있다.
     */
    @GetMapping("/{paymentId}/gateway-comparison")
    public ApiResponse<PaymentGatewayComparisonResponse> compareWithGateway(@PathVariable Long paymentId) {
        return ApiResponse.ok(paymentRecoveryQueryService.compareWithGateway(paymentId));
    }
}
