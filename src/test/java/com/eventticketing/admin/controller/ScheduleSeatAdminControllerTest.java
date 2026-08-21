package com.eventticketing.admin.controller;

import com.eventticketing.admin.service.ScheduleSeatAdminService;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ScheduleSeatAdminController.class)
@AutoConfigureMockMvc(addFilters = false)
class ScheduleSeatAdminControllerTest {

    @MockitoBean
    private ScheduleSeatAdminService ScheduleSeatAdminService;

    @MockitoBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Autowired
    private MockMvc mockMvc;

    @DisplayName("스케줄 좌석 생성 API 호출에 성공한다")
    @Test
    void create_success() throws Exception {
        //given
        when(ScheduleSeatAdminService.create(any(ScheduleSeatCreateRequest.class)))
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

        verify(ScheduleSeatAdminService).create(any(ScheduleSeatCreateRequest.class));
    }

    @DisplayName("스케줄 좌석 생성 중 예외가 발생하면 실패 응답을 반환한다")
    @Test
    void create_unhandledException_fail() throws Exception {
        //given
        when(ScheduleSeatAdminService.create(any(ScheduleSeatCreateRequest.class)))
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
                .andExpect(jsonPath("$.code").value("500"))
                .andExpect(jsonPath("$.message").value("Internal server error."));
    }
}
