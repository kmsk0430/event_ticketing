package com.eventticketing.admin.controller;

import com.eventticketing.admin.dto.scheduleseat.SectionPriceUpdateResponse;
import com.eventticketing.admin.service.AdminAuditService;
import com.eventticketing.admin.service.ScheduleSeatAdminService;
import com.eventticketing.global.config.security.jwt.MemberPrincipal;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.junit.jupiter.api.BeforeEach;
import java.util.List;
import com.eventticketing.core.scheduleseat.ScheduleSeatStatus;
import com.eventticketing.admin.dto.scheduleseat.ScheduleSeatCreateRequest;
import com.eventticketing.admin.dto.scheduleseat.ScheduleSeatResponse;
import com.eventticketing.global.config.security.jwt.JwtAuthenticationFilter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ScheduleSeatAdminController.class)
@AutoConfigureMockMvc(addFilters = false)
class ScheduleSeatAdminControllerTest {

    @MockitoBean
    private ScheduleSeatAdminService scheduleSeatAdminService;

    @MockitoBean
    private AdminAuditService adminAuditService;

    @MockitoBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void getSeatsReturnsAdminSeatData() throws Exception {
        when(scheduleSeatAdminService.getSeats(13L)).thenReturn(List.of(
                new ScheduleSeatResponse(101L, 13L, "1", ScheduleSeatStatus.AVAILABLE)));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                "/admin/event-schedules/13/seats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(101))
                .andExpect(jsonPath("$.data[0].scheduleId").value(13));
        verify(scheduleSeatAdminService).getSeats(13L);
        verifyNoInteractions(adminAuditService);
    }

    @BeforeEach
    void setUpAuthentication() {
        MemberPrincipal principal = new MemberPrincipal(1L, "admin", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, "access-token", principal.getAuthorities())
        );
    }

    @DisplayName("스케줄 좌석 생성 API 호출에 성공한다")
    @Test
    void create_success() throws Exception {
        //given
        when(scheduleSeatAdminService.create(any(ScheduleSeatCreateRequest.class)))
                .thenReturn(new ScheduleSeatResponse(
                        1L, 10L, 20L, "A", "1", "A-1", 100, 80, null, 12000L,
                        ScheduleSeatStatus.AVAILABLE));

        //when then
        mockMvc.perform(post("/admin/schedule-seats")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "scheduleId": 10,
                                  "venueSeatId": 20,
                                  "price": 12000
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1L))
                .andExpect(jsonPath("$.data.scheduleId").value(10L))
                .andExpect(jsonPath("$.data.venueSeatId").value(20L))
                .andExpect(jsonPath("$.data.seatNumber").value("A-1"))
                .andExpect(jsonPath("$.data.price").value(12000L))
                .andExpect(jsonPath("$.data.status").value("AVAILABLE"));

        verify(scheduleSeatAdminService).create(any(ScheduleSeatCreateRequest.class));
    }

    @DisplayName("스케줄 좌석 생성 중 예외가 발생하면 실패 응답을 반환한다")
    @Test
    void create_unhandledException_fail() throws Exception {
        //given
        when(scheduleSeatAdminService.create(any(ScheduleSeatCreateRequest.class)))
                .thenThrow(new RuntimeException("database connection failed"));

        //when & then
        mockMvc.perform(post("/admin/schedule-seats")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "scheduleId": 10,
                                  "venueSeatId": 20,
                                  "price": 12000
                                }
                                """))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
    }

    @DisplayName("구역 좌석 가격을 일괄 변경하고 감사 로그를 남긴다")
    @Test
    void updateSectionPrice_success() throws Exception {
        when(scheduleSeatAdminService.updateSectionPrice(10L, "A", 20000L))
                .thenReturn(new SectionPriceUpdateResponse(10L, "A", 20000L, 8, 2));

        mockMvc.perform(patch("/admin/event-schedules/10/sections/A/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"price": 20000}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.updatedCount").value(8))
                .andExpect(jsonPath("$.data.skippedCount").value(2));

        verify(adminAuditService).recordSeatPriceUpdate(
                1L, "scheduleId=10,section=A,price=20000,updated=8,skipped=2");
    }

    @DisplayName("좌석 한 개의 가격을 변경하고 감사 로그를 남긴다")
    @Test
    void updateSeatPrice_success() throws Exception {
        when(scheduleSeatAdminService.updateSeatPrice(20L, 15000L))
                .thenReturn(new ScheduleSeatResponse(
                        20L, 10L, 20L, "A", "1", "A-1", 100, 80, null, 15000L,
                        ScheduleSeatStatus.AVAILABLE));

        mockMvc.perform(patch("/admin/schedule-seats/20/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"price": 15000}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.price").value(15000));

        verify(adminAuditService).recordSeatPriceUpdate(1L, "scheduleSeatId=20,price=15000");
    }

    @DisplayName("0 이하 가격으로는 변경할 수 없다")
    @Test
    void updateSeatPrice_nonPositive_badRequest() throws Exception {
        mockMvc.perform(patch("/admin/schedule-seats/20/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"price": 0}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("price must be positive"));

        verifyNoInteractions(scheduleSeatAdminService, adminAuditService);
    }
}
