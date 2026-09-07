package com.eventticketing.admin.controller;

import com.eventticketing.admin.service.AdminAuditService;
import com.eventticketing.core.payment.PaymentCancellationType;
import com.eventticketing.core.payment.PaymentProvider;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.core.payment.failure.PaymentFailureType;
import com.eventticketing.core.payment.recovery.PaymentRecoveryResult;
import com.eventticketing.core.payment.recovery.PaymentRecoveryService;
import com.eventticketing.admin.dto.payment.PaymentManualActionResponse;
import com.eventticketing.admin.dto.payment.PaymentManualActionResponse.ManualActionOutcome;
import com.eventticketing.admin.service.PaymentManualActionService;
import com.eventticketing.admin.service.PaymentRecoveryQueryService;
import com.eventticketing.core.payment.gateway.PaymentGatewayStatus;
import com.eventticketing.core.reservation.ReservationStatus;
import com.eventticketing.admin.dto.payment.PaymentFailureResponse;
import com.eventticketing.admin.dto.payment.PaymentGatewayComparisonResponse;
import com.eventticketing.admin.dto.payment.PaymentGatewayComparisonResponse.GatewayComparison;
import com.eventticketing.admin.dto.payment.PaymentGatewayComparisonResponse.GatewayLookupOutcome;
import com.eventticketing.admin.dto.payment.PaymentGatewayComparisonResponse.GatewaySnapshot;
import com.eventticketing.admin.dto.payment.PaymentRecoveryTargetResponse;
import com.eventticketing.global.config.security.jwt.JwtAuthenticationFilter;
import com.eventticketing.global.config.security.jwt.MemberPrincipal;
import com.eventticketing.global.response.PageResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PaymentRecoveryController.class)
@AutoConfigureMockMvc(addFilters = false)
class PaymentRecoveryControllerTest {

    @MockitoBean
    private PaymentRecoveryService paymentRecoveryService;

    @MockitoBean
    private PaymentRecoveryQueryService paymentRecoveryQueryService;

    @MockitoBean
    private PaymentManualActionService paymentManualActionService;

    @MockitoBean
    private AdminAuditService adminAuditService;

    @MockitoBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Autowired
    private MockMvc mockMvc;

    @BeforeEach
    void setUpAuthentication() {
        MemberPrincipal principal = new MemberPrincipal(1L, "admin", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, "access-token", principal.getAuthorities())
        );
    }

    @DisplayName("CANCELING 수동 복구 API 호출에 성공한다")
    @Test
    void recoverCancelations_success() throws Exception {
        //given
        when(paymentRecoveryService.recoverStuckCancelations(Duration.ofSeconds(30)))
                .thenReturn(new PaymentRecoveryResult(2, 1, 1));

        //when then
        mockMvc.perform(post("/admin/payments/recovery/cancelations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scanned").value(2))
                .andExpect(jsonPath("$.data.recovered").value(1))
                .andExpect(jsonPath("$.data.failed").value(1));

        verify(paymentRecoveryService).recoverStuckCancelations(Duration.ofSeconds(30));
        verify(adminAuditService).recordPaymentRecovery(
                1L,
                "minAgeSeconds=30,scanned=2,recovered=1,failed=1,claimLost=0"
        );
    }

    @DisplayName("CANCEL_FAILED 한 건을 관리자 명령으로 재개한다")
    @Test
    void resumeCancelFailed_success() throws Exception {
        when(paymentRecoveryService.resumeCancelFailed(10L))
                .thenReturn(new PaymentRecoveryResult(1, 1, 0));

        mockMvc.perform(post("/admin/payments/recovery/10/resume-cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recovered").value(1))
                .andExpect(jsonPath("$.data.failed").value(0));

        verify(paymentRecoveryService).resumeCancelFailed(10L);
        verify(adminAuditService).recordPaymentRecovery(
                1L, "paymentId=10,action=resume-cancel,recovered=1,failed=0");
    }

    @DisplayName("음수 기준 시간으로 수동 복구를 실행할 수 없다")
    @Test
    void recoverCancelations_negativeMinAge_fail() throws Exception {
        mockMvc.perform(post("/admin/payments/recovery/cancelations")
                        .param("minAgeSeconds", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("minAgeSeconds must be zero or positive"));

        verifyNoInteractions(paymentRecoveryService);
    }

    @DisplayName("장기 체류 복구 대상 결제 목록을 조회한다")
    @Test
    void getRecoveryTargets_success() throws Exception {
        //given
        PaymentRecoveryTargetResponse target = new PaymentRecoveryTargetResponse(
                10L,
                1L,
                2L,
                "order-1",
                "payment-key",
                10000L,
                PaymentStatus.CANCELING,
                PaymentProvider.TOSS,
                "CARD",
                PaymentCancellationType.USER_REFUND,
                0,
                false,
                null,
                LocalDateTime.of(2026, 7, 11, 10, 0)
        );
        when(paymentRecoveryQueryService.getStuckPayments(eq(PaymentStatus.CANCELING), eq(Duration.ofSeconds(60)), any()))
                .thenReturn(new PageResponse<>(List.of(target), 0, 20, 1, 1, false));

        //when then
        mockMvc.perform(get("/admin/payments/recovery/targets")
                        .param("status", "CANCELING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].paymentId").value(10L))
                .andExpect(jsonPath("$.data.content[0].status").value("CANCELING"))
                .andExpect(jsonPath("$.data.content[0].cancellationType").value("USER_REFUND"))
                .andExpect(jsonPath("$.data.totalElements").value(1));

        verify(paymentRecoveryQueryService).getStuckPayments(eq(PaymentStatus.CANCELING), eq(Duration.ofSeconds(60)), any());
    }

    @DisplayName("음수 기준 시간으로 복구 대상을 조회할 수 없다")
    @Test
    void getRecoveryTargets_negativeMinAge_fail() throws Exception {
        mockMvc.perform(get("/admin/payments/recovery/targets")
                        .param("status", "CANCELING")
                        .param("minAgeSeconds", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("minAgeSeconds must be zero or positive"));

        verifyNoInteractions(paymentRecoveryService);
    }

    @DisplayName("결제 실패 이력 목록을 조회한다")
    @Test
    void getFailures_success() throws Exception {
        //given
        PaymentFailureResponse failure = new PaymentFailureResponse(
                100L,
                10L,
                PaymentFailureType.RECOVERY_FAILED,
                "Could not acquire lock.",
                0,
                false,
                LocalDateTime.of(2026, 7, 11, 10, 0)
        );
        when(paymentRecoveryQueryService.getFailures(eq(false), any()))
                .thenReturn(new PageResponse<>(List.of(failure), 0, 20, 1, 1, false));

        //when then
        mockMvc.perform(get("/admin/payments/recovery/failures")
                        .param("resolved", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].failureId").value(100L))
                .andExpect(jsonPath("$.data.content[0].paymentId").value(10L))
                .andExpect(jsonPath("$.data.content[0].type").value("RECOVERY_FAILED"))
                .andExpect(jsonPath("$.data.totalElements").value(1));

        verify(paymentRecoveryQueryService).getFailures(eq(false), any());
    }

    @DisplayName("수동 검토 대기 결제 목록을 조회한다")
    @Test
    void getManualReviews_success() throws Exception {
        //given
        PaymentRecoveryTargetResponse target = new PaymentRecoveryTargetResponse(
                10L,
                1L,
                2L,
                "order-1",
                "payment-key",
                10000L,
                PaymentStatus.APPROVED,
                PaymentProvider.TOSS,
                "CARD",
                null,
                5,
                true,
                null,
                LocalDateTime.of(2026, 8, 21, 10, 0)
        );
        when(paymentRecoveryQueryService.getManualReviewPayments(any()))
                .thenReturn(new PageResponse<>(List.of(target), 0, 20, 1, 1, false));

        //when then
        mockMvc.perform(get("/admin/payments/recovery/manual-reviews"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].paymentId").value(10L))
                .andExpect(jsonPath("$.data.content[0].manualReviewRequired").value(true))
                .andExpect(jsonPath("$.data.content[0].recoveryRetryCount").value(5))
                .andExpect(jsonPath("$.data.totalElements").value(1));

        verify(paymentRecoveryQueryService).getManualReviewPayments(any());
    }

    @DisplayName("수동 검토 결제의 PG/로컬 상태 대조 결과를 조회한다")
    @Test
    void compareWithGateway_success() throws Exception {
        //given
        PaymentRecoveryTargetResponse local = new PaymentRecoveryTargetResponse(
                10L,
                1L,
                2L,
                "order-1",
                "payment-key",
                10000L,
                PaymentStatus.APPROVED,
                PaymentProvider.TOSS,
                "CARD",
                null,
                5,
                true,
                null,
                LocalDateTime.of(2026, 8, 21, 10, 0)
        );
        PaymentGatewayComparisonResponse response = new PaymentGatewayComparisonResponse(
                local,
                ReservationStatus.PAYMENT_PENDING,
                List.of(),
                GatewayLookupOutcome.FOUND,
                new GatewaySnapshot(PaymentGatewayStatus.DONE, "payment-key", "order-1", 10000L, "CARD", null),
                new GatewayComparison(true, true, false, true, true, false)
        );
        when(paymentRecoveryQueryService.compareWithGateway(10L)).thenReturn(response);

        //when then
        mockMvc.perform(get("/admin/payments/recovery/10/gateway-comparison"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.payment.paymentId").value(10L))
                .andExpect(jsonPath("$.data.reservationStatus").value("PAYMENT_PENDING"))
                .andExpect(jsonPath("$.data.lookupOutcome").value("FOUND"))
                .andExpect(jsonPath("$.data.gateway.status").value("DONE"))
                .andExpect(jsonPath("$.data.comparison.amountMatches").value(false));

        verify(paymentRecoveryQueryService).compareWithGateway(10L);
    }

    @DisplayName("수동 검토 대상이 아닌 결제의 PG 대조 요청은 잘못된 요청으로 응답한다")
    @Test
    void compareWithGateway_invalidTarget_badRequest() throws Exception {
        when(paymentRecoveryQueryService.compareWithGateway(10L))
                .thenThrow(new IllegalArgumentException(
                        "Only manual review required or CANCEL_FAILED payment can be compared with gateway."));

        mockMvc.perform(get("/admin/payments/recovery/10/gateway-comparison"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "Only manual review required or CANCEL_FAILED payment can be compared with gateway."));
    }

    @DisplayName("CONFIRMING 수동 동기화를 실행하고 처리 전 상태와 결과를 감사 로그로 남긴다")
    @Test
    void syncConfirming_success() throws Exception {
        when(paymentManualActionService.syncConfirming(10L)).thenReturn(new PaymentManualActionResponse(
                10L, "sync-confirming", PaymentStatus.CONFIRMING, PaymentStatus.APPROVED,
                ReservationStatus.RESERVED, ManualActionOutcome.COMPLETED));

        mockMvc.perform(post("/admin/payments/recovery/10/sync-confirming"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.beforePaymentStatus").value("CONFIRMING"))
                .andExpect(jsonPath("$.data.afterPaymentStatus").value("APPROVED"))
                .andExpect(jsonPath("$.data.outcome").value("COMPLETED"));

        verify(adminAuditService).recordPaymentRecovery(
                1L, "paymentId=10,action=sync-confirming,before=CONFIRMING,after=APPROVED,outcome=COMPLETED");
    }

    @DisplayName("예약 확정 재시도를 실행하고 감사 로그를 남긴다")
    @Test
    void retryFinalize_success() throws Exception {
        when(paymentManualActionService.retryFinalize(10L)).thenReturn(new PaymentManualActionResponse(
                10L, "retry-finalize", PaymentStatus.APPROVED, PaymentStatus.APPROVED,
                ReservationStatus.RESERVED, ManualActionOutcome.COMPLETED));

        mockMvc.perform(post("/admin/payments/recovery/10/retry-finalize"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("COMPLETED"))
                .andExpect(jsonPath("$.data.reservationStatus").value("RESERVED"));

        verify(adminAuditService).recordPaymentRecovery(
                1L, "paymentId=10,action=retry-finalize,before=APPROVED,after=APPROVED,outcome=COMPLETED");
    }

    @DisplayName("수동 환불을 실행하고 사유를 포함한 감사 로그를 남긴다")
    @Test
    void manualRefund_success() throws Exception {
        when(paymentManualActionService.manualRefund(10L)).thenReturn(new PaymentManualActionResponse(
                10L, "manual-refund", PaymentStatus.APPROVED, PaymentStatus.CANCELED,
                ReservationStatus.CANCELED, ManualActionOutcome.COMPLETED));

        mockMvc.perform(post("/admin/payments/recovery/10/manual-refund")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "좌석 중복 배정으로 확정 불가"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.afterPaymentStatus").value("CANCELED"))
                .andExpect(jsonPath("$.data.outcome").value("COMPLETED"));

        verify(adminAuditService).recordPaymentRecovery(
                1L,
                "paymentId=10,action=manual-refund,before=APPROVED,after=CANCELED,outcome=COMPLETED"
                        + ",reason=좌석 중복 배정으로 확정 불가");
    }

    @DisplayName("사유 없는 수동 환불 요청은 거절한다")
    @Test
    void manualRefund_blankReason_badRequest() throws Exception {
        mockMvc.perform(post("/admin/payments/recovery/10/manual-refund")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "  "}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Manual refund reason is required."));

        verifyNoInteractions(paymentManualActionService);
    }

    @DisplayName("기존 일반 사용자 복구 경로는 찾을 수 없음으로 응답한다")
    @Test
    void legacyRecoveryPath_notFound() throws Exception {
        mockMvc.perform(post("/payments/recovery/cancelations"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Resource not found."));
    }
}
