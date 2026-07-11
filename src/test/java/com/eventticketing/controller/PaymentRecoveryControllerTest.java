package com.eventticketing.controller;

import com.eventticketing.domain.payment.PaymentCancellationType;
import com.eventticketing.domain.payment.PaymentProvider;
import com.eventticketing.domain.payment.PaymentStatus;
import com.eventticketing.domain.payment.failure.PaymentFailureType;
import com.eventticketing.domain.payment.recovery.PaymentRecoveryResult;
import com.eventticketing.domain.payment.recovery.PaymentRecoveryService;
import com.eventticketing.dto.payment.PaymentFailureResponse;
import com.eventticketing.dto.payment.PaymentRecoveryTargetResponse;
import com.eventticketing.global.config.security.jwt.JwtAuthenticationFilter;
import com.eventticketing.global.response.PageResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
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
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Autowired
    private MockMvc mockMvc;

    @DisplayName("CANCELING 수동 복구 API 호출에 성공한다")
    @Test
    void recoverCancelations_success() throws Exception {
        //given
        when(paymentRecoveryService.recoverStuckCancelations(Duration.ofSeconds(30)))
                .thenReturn(new PaymentRecoveryResult(2, 1, 1));

        //when then
        mockMvc.perform(post("/payments/recovery/cancelations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scanned").value(2))
                .andExpect(jsonPath("$.data.recovered").value(1))
                .andExpect(jsonPath("$.data.failed").value(1));

        verify(paymentRecoveryService).recoverStuckCancelations(Duration.ofSeconds(30));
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
                PaymentCancellationType.USER_REFUND,
                0,
                false,
                null,
                LocalDateTime.of(2026, 7, 11, 10, 0)
        );
        when(paymentRecoveryService.getStuckPayments(eq(PaymentStatus.CANCELING), eq(Duration.ofSeconds(60)), any()))
                .thenReturn(new PageResponse<>(List.of(target), 0, 20, 1, 1, false));

        //when then
        mockMvc.perform(get("/payments/recovery/targets")
                        .param("status", "CANCELING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].paymentId").value(10L))
                .andExpect(jsonPath("$.data.content[0].status").value("CANCELING"))
                .andExpect(jsonPath("$.data.content[0].cancellationType").value("USER_REFUND"))
                .andExpect(jsonPath("$.data.totalElements").value(1));

        verify(paymentRecoveryService).getStuckPayments(eq(PaymentStatus.CANCELING), eq(Duration.ofSeconds(60)), any());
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
        when(paymentRecoveryService.getFailures(eq(false), any()))
                .thenReturn(new PageResponse<>(List.of(failure), 0, 20, 1, 1, false));

        //when then
        mockMvc.perform(get("/payments/recovery/failures")
                        .param("resolved", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].failureId").value(100L))
                .andExpect(jsonPath("$.data.content[0].paymentId").value(10L))
                .andExpect(jsonPath("$.data.content[0].type").value("RECOVERY_FAILED"))
                .andExpect(jsonPath("$.data.totalElements").value(1));

        verify(paymentRecoveryService).getFailures(eq(false), any());
    }
}
