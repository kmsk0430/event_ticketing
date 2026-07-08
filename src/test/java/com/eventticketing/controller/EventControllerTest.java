package com.eventticketing.controller;

import com.eventticketing.domain.event.EventService;
import com.eventticketing.dto.event.EventCreateRequest;
import com.eventticketing.dto.event.EventResponse;
import com.eventticketing.dto.event.EventScheduleCreateRequest;
import com.eventticketing.dto.event.EventScheduleResponse;
import com.eventticketing.global.config.security.jwt.JwtAuthenticationFilter;
import com.eventticketing.global.response.PageResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(EventController.class)
@AutoConfigureMockMvc(addFilters = false)
class EventControllerTest {

    @MockitoBean
    private EventService eventService;

    @MockitoBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Autowired
    private MockMvc mockMvc;

    @DisplayName("이벤트 생성 API 호출에 성공한다")
    @Test
    void create_success() throws Exception {
        //given
        when(eventService.create(any(EventCreateRequest.class)))
                .thenReturn(new EventResponse(1L, 10L, "Spring Concert"));

        //when then
        mockMvc.perform(post("/events")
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

        verify(eventService).create(any(EventCreateRequest.class));
    }

    @DisplayName("이벤트 목록 조회 API 호출에 성공한다")
    @Test
    void getEvents_success() throws Exception {
        //given
        PageResponse<EventResponse> page = new PageResponse<>(
                List.of(new EventResponse(1L, 10L, "Spring Concert")),
                0, 20, 1L, 1, false
        );
        when(eventService.getEvents(isNull(), any(Pageable.class))).thenReturn(page);

        //when then
        mockMvc.perform(get("/events"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].id").value(1L))
                .andExpect(jsonPath("$.data.content[0].title").value("Spring Concert"))
                .andExpect(jsonPath("$.data.totalElements").value(1L))
                .andExpect(jsonPath("$.data.hasNext").value(false));

        verify(eventService).getEvents(isNull(), any(Pageable.class));
    }

    @DisplayName("이벤트 단건 조회 API 호출에 성공한다")
    @Test
    void getEvent_success() throws Exception {
        //given
        when(eventService.getEvent(1L)).thenReturn(new EventResponse(1L, 10L, "Spring Concert"));

        //when then
        mockMvc.perform(get("/events/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1L))
                .andExpect(jsonPath("$.data.venueId").value(10L))
                .andExpect(jsonPath("$.data.title").value("Spring Concert"));

        verify(eventService).getEvent(1L);
    }

    @DisplayName("이벤트 회차 목록 조회 API 호출에 성공한다")
    @Test
    void getSchedules_success() throws Exception {
        //given
        LocalDateTime startsAt = LocalDateTime.of(2026, 6, 1, 19, 0);
        when(eventService.getSchedules(eq(1L), eq(false)))
                .thenReturn(List.of(new EventScheduleResponse(5L, 1L, startsAt, startsAt.plusHours(2))));

        //when then
        mockMvc.perform(get("/events/1/schedules"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(5L))
                .andExpect(jsonPath("$.data[0].eventId").value(1L));

        verify(eventService).getSchedules(eq(1L), eq(false));
    }

    @DisplayName("이벤트 회차 단건 조회 API 호출에 성공한다")
    @Test
    void getSchedule_success() throws Exception {
        //given
        LocalDateTime startsAt = LocalDateTime.of(2026, 6, 1, 19, 0);
        when(eventService.getSchedule(5L))
                .thenReturn(new EventScheduleResponse(5L, 1L, startsAt, startsAt.plusHours(2)));

        //when then
        mockMvc.perform(get("/event-schedules/5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(5L))
                .andExpect(jsonPath("$.data.eventId").value(1L))
                .andExpect(jsonPath("$.data.startsAt").value("2026-06-01T19:00:00"));

        verify(eventService).getSchedule(5L);
    }

    @DisplayName("이벤트 스케줄 생성 API 호출에 성공한다")
    @Test
    void createSchedule_success() throws Exception {
        //given
        LocalDateTime startsAt = LocalDateTime.of(2026, 6, 1, 19, 0);
        LocalDateTime endsAt = LocalDateTime.of(2026, 6, 1, 21, 0);
        when(eventService.createSchedule(any(EventScheduleCreateRequest.class)))
                .thenReturn(new EventScheduleResponse(1L, 10L, startsAt, endsAt));

        //when then
        mockMvc.perform(post("/event-schedules")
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

        verify(eventService).createSchedule(any(EventScheduleCreateRequest.class));
    }
}
