package com.seatflow.seatflow.controller;

import com.seatflow.seatflow.domain.reservation.ReservationService;
import com.seatflow.seatflow.domain.reservation.ReservationStatus;
import com.seatflow.seatflow.dto.reservation.ReservationConfirmRequest;
import com.seatflow.seatflow.dto.reservation.ReservationHoldRequest;
import com.seatflow.seatflow.dto.reservation.ReservationResponse;
import com.seatflow.seatflow.global.config.security.jwt.JwtAuthenticationFilter;
import com.seatflow.seatflow.global.config.security.jwt.MemberPrincipal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.AfterEach;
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

    @DisplayName("조건부 업데이트 방식 좌석 선점에 성공한다.")
    @Test
    void holdWithConditionalUpdate_success() throws Exception {
        //given
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        ReservationResponse response = holdResponse();
        when(reservationService.holdWithConditionalUpdate(eq(1L), any(ReservationHoldRequest.class)))
                .thenReturn(response);

        //when then
        mockMvc.perform(post("/reservations/conditional/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "seatId": 10
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1L))
                .andExpect(jsonPath("$.data.memberId").value(1L))
                .andExpect(jsonPath("$.data.seatId").value(10L))
                .andExpect(jsonPath("$.data.status").value("HOLD"));

        verify(reservationService).holdWithConditionalUpdate(eq(1L), any(ReservationHoldRequest.class));
    }

    @DisplayName("Redis 방식 좌석 선점에 성공한다.")
    @Test
    void holdWithRedis_success() throws Exception {
        //given
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        when(reservationService.holdWithRedis(eq(1L), any(ReservationHoldRequest.class)))
                .thenReturn(holdResponse());

        //when then
        mockMvc.perform(post("/reservations/redis/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "seatId": 10
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("HOLD"));

        verify(reservationService).holdWithRedis(eq(1L), any(ReservationHoldRequest.class));
    }

    @DisplayName("비관적 락 방식 좌석 선점에 성공한다.")
    @Test
    void holdWithPessimisticLock_success() throws Exception {
        //given
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        when(reservationService.holdWithPessimisticLock(eq(1L), any(ReservationHoldRequest.class)))
                .thenReturn(holdResponse());

        //when then
        mockMvc.perform(post("/reservations/pessimistic/hold")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "seatId": 10
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("HOLD"));

        verify(reservationService).holdWithPessimisticLock(eq(1L), any(ReservationHoldRequest.class));
    }

    @DisplayName("예약 확정에 성공한다.")
    @Test
    void confirm_success() throws Exception {
        //given
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        ReservationResponse response = new ReservationResponse(
                1L,
                1L,
                10L,
                ReservationStatus.RESERVED,
                LocalDateTime.of(2026, 5, 10, 10, 0),
                LocalDateTime.of(2026, 5, 10, 12, 0),
                null
        );
        when(reservationService.confirm(eq(1L), eq(1L), any(ReservationConfirmRequest.class)))
                .thenReturn(response);

        //when then
        mockMvc.perform(patch("/reservations/1/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "startAt": "2026-05-10T10:00:00",
                                  "endAt": "2026-05-10T12:00:00"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1L))
                .andExpect(jsonPath("$.data.status").value("RESERVED"));

        verify(reservationService).confirm(eq(1L), eq(1L), any(ReservationConfirmRequest.class));
    }

    @DisplayName("예약 만료 처리에 성공한다.")
    @Test
    void expire_success() throws Exception {
        //given
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        ReservationResponse response = new ReservationResponse(
                1L,
                1L,
                10L,
                ReservationStatus.EXPIRED,
                null,
                null,
                LocalDateTime.of(2026, 5, 10, 10, 5)
        );
        when(reservationService.expire(1L, 1L)).thenReturn(response);

        //when then
        mockMvc.perform(patch("/reservations/1/expire"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1L))
                .andExpect(jsonPath("$.data.status").value("EXPIRED"));

        verify(reservationService).expire(1L, 1L);
    }

    private ReservationResponse holdResponse() {
        return new ReservationResponse(
                1L,
                1L,
                10L,
                ReservationStatus.HOLD,
                null,
                null,
                LocalDateTime.of(2026, 5, 10, 10, 5)
        );
    }

    private UsernamePasswordAuthenticationToken authenticationToken(MemberPrincipal principal) {
        return new UsernamePasswordAuthenticationToken(principal, "access-token", principal.getAuthorities());
    }
}
