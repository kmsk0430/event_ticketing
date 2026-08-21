package com.eventticketing.admin.controller;

import com.eventticketing.admin.dto.event.EventCreateRequest;
import com.eventticketing.admin.dto.event.EventResponse;
import com.eventticketing.admin.dto.event.EventScheduleCreateRequest;
import com.eventticketing.admin.dto.event.EventScheduleResponse;
import com.eventticketing.admin.service.EventAdminService;
import com.eventticketing.global.config.security.jwt.JwtAuthenticationFilter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(EventAdminController.class)
@AutoConfigureMockMvc(addFilters = false)
class EventAdminControllerTest {

    @MockitoBean
    private EventAdminService eventAdminService;

    @MockitoBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Autowired
    private MockMvc mockMvc;

    @DisplayName("이벤트 생성 API 호출에 성공한다")
    @Test
    void create_success() throws Exception {
        //given
        when(eventAdminService.create(any(EventCreateRequest.class)))
                .thenReturn(new EventResponse(1L, 10L, "Spring Concert"));

        //when then
        mockMvc.perform(post("/admin/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "venueId": 10,
                                  "title": "Spring Concert"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1L))
                .andExpect(jsonPath("$.data.venueId").value(10L))
                .andExpect(jsonPath("$.data.title").value("Spring Concert"));

        verify(eventAdminService).create(any(EventCreateRequest.class));
    }

    @DisplayName("이벤트 스케줄 생성 API 호출에 성공한다")
    @Test
    void createSchedule_success() throws Exception {
        //given
        LocalDateTime startsAt = LocalDateTime.of(2026, 6, 1, 19, 0);
        LocalDateTime endsAt = LocalDateTime.of(2026, 6, 1, 21, 0);
        when(eventAdminService.createSchedule(any(EventScheduleCreateRequest.class)))
                .thenReturn(new EventScheduleResponse(1L, 10L, startsAt, endsAt));

        //when then
        mockMvc.perform(post("/admin/event-schedules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "eventId": 10,
                                  "startsAt": "2026-06-01T19:00:00",
                                  "endsAt": "2026-06-01T21:00:00",
                                  "defaultPrice": 12000
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1L))
                .andExpect(jsonPath("$.data.eventId").value(10L))
                .andExpect(jsonPath("$.data.startsAt").value("2026-06-01T19:00:00"))
                .andExpect(jsonPath("$.data.endsAt").value("2026-06-01T21:00:00"));

        verify(eventAdminService).createSchedule(any(EventScheduleCreateRequest.class));
    }
}
