package com.eventticketing.controller;

import com.eventticketing.domain.reservation.ReservationService;
import com.eventticketing.domain.reservation.ReservationStatus;
import com.eventticketing.dto.reservation.ReservationHoldRequest;
import com.eventticketing.dto.reservation.ReservationResponse;
import com.eventticketing.dto.reservation.ReservationSummaryResponse;
import com.eventticketing.domain.venue.VenueSeatType;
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

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ReservationController.class)
@AutoConfigureMockMvc(addFilters = false)
class ReservationControllerTest {

    @MockitoBean
    private ReservationService reservationService;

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
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        ReservationResponse response = holdResponse();
        when(reservationService.holdWithConditionalUpdate(eq(1L), any(ReservationHoldRequest.class)))
                .thenReturn(response);

        mockMvc.perform(post("/reservations/conditional/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "scheduleId": 100,
                                  "scheduleSeatId": 10
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1L))
                .andExpect(jsonPath("$.data.memberId").value(1L))
                .andExpect(jsonPath("$.data.scheduleSeatId").value(10L))
                .andExpect(jsonPath("$.data.status").value("HOLD"));

        verify(reservationService).holdWithConditionalUpdate(eq(1L), any(ReservationHoldRequest.class));
    }

    @DisplayName("Redis 방식으로 좌석 선점 API 호출에 성공한다")
    @Test
    void holdWithRedis_success() throws Exception {
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        when(reservationService.holdWithRedis(eq(1L), any(ReservationHoldRequest.class)))
                .thenReturn(holdResponse());

        mockMvc.perform(post("/reservations/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "scheduleId": 100,
                                  "scheduleSeatId": 10
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("HOLD"));

        verify(reservationService).holdWithRedis(eq(1L), any(ReservationHoldRequest.class));
    }

    @DisplayName("비관적 락 방식으로 좌석 선점 API 호출에 성공한다")
    @Test
    void holdWithPessimisticLock_success() throws Exception {
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        when(reservationService.holdWithPessimisticLock(eq(1L), any(ReservationHoldRequest.class)))
                .thenReturn(holdResponse());

        mockMvc.perform(post("/reservations/pessimistic/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "scheduleId": 100,
                                  "scheduleSeatId": 10
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("HOLD"));

        verify(reservationService).holdWithPessimisticLock(eq(1L), any(ReservationHoldRequest.class));
    }

    @DisplayName("내 예약 목록 조회 API 호출에 성공한다")
    @Test
    void getMyReservations_success() throws Exception {
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        when(reservationService.getMyReservations(eq(1L), any()))
                .thenReturn(new PageResponse<>(List.of(summaryResponse()), 0, 20, 1L, 1, false));

        mockMvc.perform(get("/reservations/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].id").value(1L))
                .andExpect(jsonPath("$.data.content[0].status").value("HOLD"))
                .andExpect(jsonPath("$.data.content[0].eventTitle").value("Spring Concert"))
                .andExpect(jsonPath("$.data.content[0].seatNumber").value("1"))
                .andExpect(jsonPath("$.data.totalElements").value(1));

        verify(reservationService).getMyReservations(eq(1L), any());
    }

    @DisplayName("예약 상세 조회 API 호출에 성공한다")
    @Test
    void getReservation_success() throws Exception {
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        when(reservationService.getReservation(1L, 1L)).thenReturn(holdResponse());

        mockMvc.perform(get("/reservations/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1L))
                .andExpect(jsonPath("$.data.memberId").value(1L))
                .andExpect(jsonPath("$.data.status").value("HOLD"));

        verify(reservationService).getReservation(1L, 1L);
    }

    @DisplayName("예약 취소 API 호출에 성공한다")
    @Test
    void cancel_success() throws Exception {
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        ReservationResponse response = new ReservationResponse(
                1L,
                1L,
                100L,
                10L,
                ReservationStatus.CANCELED,
                LocalDateTime.of(2026, 5, 10, 10, 5)
        );
        when(reservationService.cancel(1L, 1L)).thenReturn(response);

        mockMvc.perform(patch("/reservations/1/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1L))
                .andExpect(jsonPath("$.data.status").value("CANCELED"));

        verify(reservationService).cancel(1L, 1L);
    }

    private ReservationResponse holdResponse() {
        return new ReservationResponse(
                1L,
                1L,
                100L,
                10L,
                ReservationStatus.HOLD,
                LocalDateTime.of(2026, 5, 10, 10, 5)
        );
    }

    private ReservationSummaryResponse summaryResponse() {
        return new ReservationSummaryResponse(
                1L, ReservationStatus.HOLD, LocalDateTime.of(2026, 5, 10, 10, 5),
                100L, LocalDateTime.of(2026, 5, 10, 19, 0), "Spring Concert",
                10L, "A", "1", "1", VenueSeatType.VIP
        );
    }

    private UsernamePasswordAuthenticationToken authenticationToken(MemberPrincipal principal) {
        return new UsernamePasswordAuthenticationToken(principal, "access-token", principal.getAuthorities());
    }
}
