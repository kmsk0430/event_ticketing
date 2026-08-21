package com.eventticketing.user.controller;

import com.eventticketing.user.service.ReservationConcurrencyExperimentService;
import com.eventticketing.core.reservation.ReservationStatus;
import com.eventticketing.user.dto.reservation.ReservationHoldRequest;
import com.eventticketing.user.dto.reservation.ReservationResponse;
import com.eventticketing.global.config.security.jwt.JwtAuthenticationFilter;
import com.eventticketing.global.config.security.jwt.MemberPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@WebMvcTest(ReservationExperimentController.class)
@AutoConfigureMockMvc(addFilters = false)
class ReservationExperimentControllerTest {

    @MockitoBean
    private ReservationConcurrencyExperimentService reservationConcurrencyExperimentService;

    @MockitoBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Autowired
    private MockMvc mockMvc;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @DisplayName("조건부 업데이트 방식으로 좌석 선점 API 호출에 성공한다")
    @Test
    void holdWithConditionalUpdate_success() throws Exception {
        authenticate();
        when(reservationConcurrencyExperimentService.holdWithConditionalUpdate(eq(1L), any(ReservationHoldRequest.class)))
                .thenReturn(holdResponse());

        mockMvc.perform(post("/reservations/conditional/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("HOLD"));

        verify(reservationConcurrencyExperimentService)
                .holdWithConditionalUpdate(eq(1L), any(ReservationHoldRequest.class));
    }

    @DisplayName("비관적 락 방식으로 좌석 선점 API 호출에 성공한다")
    @Test
    void holdWithPessimisticLock_success() throws Exception {
        authenticate();
        when(reservationConcurrencyExperimentService.holdWithPessimisticLock(eq(1L), any(ReservationHoldRequest.class)))
                .thenReturn(holdResponse());

        mockMvc.perform(post("/reservations/pessimistic/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("HOLD"));

        verify(reservationConcurrencyExperimentService)
                .holdWithPessimisticLock(eq(1L), any(ReservationHoldRequest.class));
    }

    private void authenticate() {
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, "access-token", principal.getAuthorities())
        );
    }

    private String requestBody() {
        return """
                {
                  "scheduleId": 100,
                  "scheduleSeatId": 10
                }
                """;
    }

    private ReservationResponse holdResponse() {
        return new ReservationResponse(
                1L, 1L, 100L, 10L, ReservationStatus.HOLD,
                LocalDateTime.of(2026, 5, 10, 10, 5)
        );
    }
}
