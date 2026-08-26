package com.eventticketing.admin.controller;

import com.eventticketing.admin.dto.payment.PaymentGatewayComparisonResponse;
import com.eventticketing.admin.dto.payment.PaymentGatewayComparisonResponse.GatewayComparison;
import com.eventticketing.admin.dto.payment.PaymentGatewayComparisonResponse.GatewayLookupOutcome;
import com.eventticketing.admin.dto.payment.PaymentGatewayComparisonResponse.GatewaySnapshot;
import com.eventticketing.admin.dto.payment.PaymentRecoveryTargetResponse;
import com.eventticketing.admin.service.PaymentRecoveryQueryService;
import com.eventticketing.core.payment.PaymentProvider;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.core.payment.gateway.PaymentGatewayStatus;
import com.eventticketing.core.reservation.ReservationStatus;
import com.eventticketing.global.config.security.jwt.JwtAuthenticationFilter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PaymentReconciliationController.class)
@AutoConfigureMockMvc(addFilters = false)
class PaymentReconciliationControllerTest {

    @MockitoBean
    private PaymentRecoveryQueryService paymentRecoveryQueryService;

    @MockitoBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Autowired
    private MockMvc mockMvc;

    @DisplayName("일반 결제 한 건의 PG 대사 결과를 조회한다")
    @Test
    void reconcile_success() throws Exception {
        PaymentRecoveryTargetResponse payment = new PaymentRecoveryTargetResponse(
                10L, 1L, 2L, "order-1", "payment-key", 10000L,
                PaymentStatus.APPROVED, PaymentProvider.TOSS, "CARD", null, 0, false,
                null, LocalDateTime.of(2026, 8, 26, 10, 0));
        PaymentGatewayComparisonResponse response = new PaymentGatewayComparisonResponse(
                payment, ReservationStatus.RESERVED, List.of(), GatewayLookupOutcome.FOUND,
                new GatewaySnapshot(PaymentGatewayStatus.DONE, "payment-key", "order-1", 10000L, "CARD", null),
                new GatewayComparison(true, true, true, true, true, true));
        when(paymentRecoveryQueryService.reconcile(10L)).thenReturn(response);

        mockMvc.perform(get("/admin/payments/10/reconciliation"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.payment.paymentId").value(10L))
                .andExpect(jsonPath("$.data.lookupOutcome").value("FOUND"))
                .andExpect(jsonPath("$.data.comparison.statusMatches").value(true))
                .andExpect(jsonPath("$.data.comparison.matched").value(true));

        verify(paymentRecoveryQueryService).reconcile(10L);
    }
}
