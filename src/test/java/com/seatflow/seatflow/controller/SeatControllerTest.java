package com.seatflow.seatflow.controller;

import com.seatflow.seatflow.domain.seat.SeatService;
import com.seatflow.seatflow.domain.seat.SeatStatus;
import com.seatflow.seatflow.dto.seat.SeatCreateRequest;
import com.seatflow.seatflow.dto.seat.SeatResponse;
import com.seatflow.seatflow.global.config.security.jwt.JwtAuthenticationFilter;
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

@WebMvcTest(SeatController.class)
@AutoConfigureMockMvc(addFilters = false)
class SeatControllerTest {

    @MockitoBean
    private SeatService seatService;

    @MockitoBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Autowired
    private MockMvc mockMvc;

    @DisplayName("좌석 생성에 성공한다.")
    @Test
    void create_success() throws Exception {
        //given
        when(seatService.create(any(SeatCreateRequest.class)))
                .thenReturn(new SeatResponse(1L, "A-1", SeatStatus.AVAILABLE));

        //when then
        mockMvc.perform(post("/seats")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "seatNumber": "A-1"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1L))
                .andExpect(jsonPath("$.data.seatNumber").value("A-1"))
                .andExpect(jsonPath("$.data.status").value("AVAILABLE"));

        verify(seatService).create(any(SeatCreateRequest.class));
    }

    @DisplayName("예상하지 못한 예외가 발생하면 500을 응답한다.")
    @Test
    void create_unhandledException_fail() throws Exception {
        //given
        when(seatService.create(any(SeatCreateRequest.class)))
                .thenThrow(new RuntimeException("database connection failed"));

        //when & then
        mockMvc.perform(post("/seats")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "seatNumber": "A-1"
                                }
                                """))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("500"))
                .andExpect(jsonPath("$.message").value("Internal server error."));
    }
}
