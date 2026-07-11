package com.eventticketing.controller;

import com.eventticketing.domain.payment.PaymentStatus;
import com.eventticketing.domain.payment.recovery.PaymentRecoveryResult;
import com.eventticketing.domain.payment.recovery.PaymentRecoveryService;
import com.eventticketing.dto.payment.PaymentFailureResponse;
import com.eventticketing.dto.payment.PaymentRecoveryTargetResponse;
import com.eventticketing.global.response.ApiResponse;
import com.eventticketing.global.response.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * CANCELING에 멈춘 결제 복구를 수동으로 트리거하는 운영 API. 스케줄러를 기다리지 않고 즉시 돌릴 때 쓴다.
 *
 * <p>보안(의도적 보류): 현재는 인증만 요구하고 역할 구분이 없어 로그인한 사용자라면 누구나 호출할 수 있다.
 * 권한/롤 체계 자체가 아직 개발 전이라 단독 선반영하지 않는다. 관리자 기능 개발 착수 시 ADMIN 전용으로
 * 막고 재검토한다. (AGENTS.md "보류된 결정" 참조)
 *
 * <p>{@code minAgeSeconds} 기본값(30초)은 정상 환불이 진행 중인 CANCELING 건을 잡아 PG 취소를 중복
 * 호출하는 레이스를 막기 위한 안전장치다. 테스트 등에서 즉시 처리하려면 0을 넘길 수 있으나, 진행 중
 * 환불과의 충돌 가능성을 감수해야 한다.
 */
@RestController
@RequiredArgsConstructor
public class PaymentRecoveryController {

    private final PaymentRecoveryService paymentRecoveryService;

    @PostMapping("/payments/recovery/cancelations")
    public ApiResponse<PaymentRecoveryResult> recoverCancelations(
            @RequestParam(name = "minAgeSeconds", defaultValue = "30") long minAgeSeconds
    ) {
        return ApiResponse.ok(paymentRecoveryService.recoverStuckCancelations(Duration.ofSeconds(minAgeSeconds)));
    }

    @GetMapping("/payments/recovery/targets")
    public ApiResponse<PageResponse<PaymentRecoveryTargetResponse>> getRecoveryTargets(
            @RequestParam PaymentStatus status,
            @RequestParam(name = "minAgeSeconds", defaultValue = "60") long minAgeSeconds,
            @PageableDefault(size = 20, sort = "updatedAt", direction = Sort.Direction.ASC) Pageable pageable
    ) {
        return ApiResponse.ok(paymentRecoveryService.getStuckPayments(
                status,
                Duration.ofSeconds(minAgeSeconds),
                pageable
        ));
    }

    @GetMapping("/payments/recovery/failures")
    public ApiResponse<PageResponse<PaymentFailureResponse>> getFailures(
            @RequestParam(required = false) Boolean resolved,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ApiResponse.ok(paymentRecoveryService.getFailures(resolved, pageable));
    }
}
