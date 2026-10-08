package com.eventticketing.user.controller;

import com.eventticketing.user.service.PaymentConfirmOutcome;
import com.eventticketing.user.service.PaymentRefundOutcome;
import com.eventticketing.core.payment.PaymentProvider;
import com.eventticketing.user.service.PaymentQueryService;
import com.eventticketing.user.service.PaymentService;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.user.dto.payment.PaymentReadyResponse;
import com.eventticketing.user.dto.payment.PaymentResponse;
import com.eventticketing.user.dto.payment.PaymentSummaryResponse;
import com.eventticketing.core.venue.VenueSeatType;

import java.time.LocalDateTime;
import com.eventticketing.global.config.security.jwt.JwtAuthenticationFilter;
import com.eventticketing.global.config.security.jwt.MemberPrincipal;
import com.eventticketing.global.response.PageResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PaymentController.class)
@AutoConfigureMockMvc(addFilters = false)
class PaymentControllerTest {

    @MockitoBean
    private PaymentService paymentService;

    @MockitoBean
    private PaymentQueryService paymentQueryService;

    @MockitoBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Autowired
    private MockMvc mockMvc;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @DisplayName("Toss 결제 준비 API 호출에 성공한다")
    @Test
    void ready_success() throws Exception {
        //given
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        when(paymentService.ready(eq(1L), any()))
                .thenReturn(new PaymentReadyResponse(
                        10L,
                        1L,
                        "order-1",
                        10000L,
                        PaymentStatus.READY,
                        LocalDateTime.now().plusMinutes(5),
                        "test_ck_sample",
                        "Reservation 1",
                        "http://localhost/success",
                        "http://localhost/fail"
                ));

        //when then
        mockMvc.perform(post("/payments/toss/ready")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reservationId": 1
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.paymentId").value(10L))
                .andExpect(jsonPath("$.data.status").value("READY"))
                .andExpect(jsonPath("$.data.clientKey").value("test_ck_sample"));

        verify(paymentService).ready(eq(1L), any());
    }

    @DisplayName("Toss 결제 승인 API 호출에 성공한다")
    @Test
    void confirm_success() throws Exception {
        //given
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        when(paymentService.confirm(eq(1L), any()))
                .thenReturn(new PaymentConfirmOutcome(
                        new PaymentResponse(
                                10L,
                                1L,
                                "order-1",
                                "payment-key",
                                10000L,
                                PaymentStatus.APPROVED,
                                PaymentProvider.TOSS
                        ),
                        true
                ));

        //when then
        mockMvc.perform(post("/payments/toss/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "paymentKey": "payment-key",
                                  "orderId": "order-1",
                                  "amount": 10000
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.paymentId").value(10L))
                .andExpect(jsonPath("$.data.status").value("APPROVED"));

        verify(paymentService).confirm(eq(1L), any());
    }

    @DisplayName("예약 확정이 복구 잡으로 넘어가면 결제 승인 API가 202를 반환한다")
    @Test
    void confirm_pendingRecovery_returnsAccepted() throws Exception {
        //given
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        when(paymentService.confirm(eq(1L), any()))
                .thenReturn(new PaymentConfirmOutcome(
                        new PaymentResponse(
                                10L,
                                1L,
                                "order-1",
                                "payment-key",
                                10000L,
                                PaymentStatus.APPROVED,
                                PaymentProvider.TOSS
                        ),
                        false
                ));

        //when then
        // 결제는 승인됐지만 예약 확정은 진행 중이다. 본문 형식은 200일 때와 같고 HTTP 상태로만 구분한다.
        mockMvc.perform(post("/payments/toss/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "paymentKey": "payment-key",
                                  "orderId": "order-1",
                                  "amount": 10000
                                }
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.paymentId").value(10L))
                .andExpect(jsonPath("$.data.status").value("APPROVED"));

        verify(paymentService).confirm(eq(1L), any());
    }

    @DisplayName("Toss 결제 환불 API 호출에 성공한다")
    @Test
    void refund_success() throws Exception {
        //given
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        when(paymentService.refund(eq(1L), eq(1L)))
                .thenReturn(new PaymentRefundOutcome(new PaymentResponse(
                        10L,
                        1L,
                        "order-1",
                        "payment-key",
                        10000L,
                        PaymentStatus.CANCELED,
                        PaymentProvider.TOSS
                ), true));

        //when then
        mockMvc.perform(post("/payments/toss/refund")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reservationId": 1
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.paymentId").value(10L))
                .andExpect(jsonPath("$.data.status").value("CANCELED"));

        verify(paymentService).refund(eq(1L), eq(1L));
    }

    @DisplayName("환불 복구가 진행 중이면 202를 반환한다")
    @Test
    void refund_pendingRecovery() throws Exception {
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        when(paymentService.refund(1L, 1L))
                .thenReturn(new PaymentRefundOutcome(new PaymentResponse(
                        10L,
                        1L,
                        "order-1",
                        "payment-key",
                        10000L,
                        PaymentStatus.CANCELING,
                        PaymentProvider.TOSS
                ), false));

        mockMvc.perform(post("/payments/toss/refund")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reservationId": 1
                                }
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.status").value("CANCELING"));
    }

    @DisplayName("내 결제 목록 조회 API 호출에 성공한다")
    @Test
    void getMyPayments_success() throws Exception {
        //given
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        PaymentSummaryResponse payment = new PaymentSummaryResponse(
                10L, 1L, "order-1", 10000L, PaymentStatus.APPROVED, PaymentProvider.TOSS,
                LocalDateTime.of(2026, 5, 10, 19, 0), "Spring Concert",
                "A", "1", "1", VenueSeatType.VIP
        );
        when(paymentQueryService.getMyPayments(eq(1L), any()))
                .thenReturn(new PageResponse<>(List.of(payment), 0, 20, 1, 1, false));

        //when then
        mockMvc.perform(get("/payments/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].paymentId").value(10L))
                .andExpect(jsonPath("$.data.content[0].status").value("APPROVED"))
                .andExpect(jsonPath("$.data.content[0].eventTitle").value("Spring Concert"))
                .andExpect(jsonPath("$.data.totalElements").value(1));

        verify(paymentQueryService).getMyPayments(eq(1L), any());
    }

    @DisplayName("결제 상세 조회 API 호출에 성공한다")
    @Test
    void getPayment_success() throws Exception {
        //given
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        when(paymentQueryService.getPayment(1L, 10L))
                .thenReturn(new PaymentResponse(
                        10L, 1L, "order-1", "payment-key", 10000L,
                        PaymentStatus.APPROVED, PaymentProvider.TOSS
                ));

        //when then
        mockMvc.perform(get("/payments/{paymentId}", 10L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.paymentId").value(10L))
                .andExpect(jsonPath("$.data.orderId").value("order-1"));

        verify(paymentQueryService).getPayment(1L, 10L);
    }

    private UsernamePasswordAuthenticationToken authenticationToken(MemberPrincipal principal) {
        return new UsernamePasswordAuthenticationToken(principal, "access-token", principal.getAuthorities());
    }
}
