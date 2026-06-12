package com.eventticketing.global.config.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
class SecurityConfigTest {

    @Autowired
    private MockMvc mockMvc;

    @DisplayName("비로그인 사용자가 이벤트 목록을 조회할 수 있다")
    @Test
    void getEvents_permitAll() throws Exception {
        mockMvc.perform(get("/events"))
                .andExpect(status().isOk());
    }

    @DisplayName("비로그인 사용자가 회차 좌석 조회 API까지 접근할 수 있다")
    @Test
    void getScheduleSeats_permitAll() throws Exception {
        mockMvc.perform(get("/event-schedules/999/seats"))
                .andExpect(status().isBadRequest());
    }

    @DisplayName("비로그인 사용자가 Prometheus 메트릭을 조회할 수 있다")
    @Test
    void prometheusMetrics_permitAll() throws Exception {
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk());
    }

    @DisplayName("비로그인 사용자는 일반 Actuator metrics endpoint를 조회할 수 없다")
    @Test
    void actuatorMetrics_requiresAuthentication() throws Exception {
        mockMvc.perform(get("/actuator/metrics"))
                .andExpect(status().isUnauthorized());
    }

    @DisplayName("비로그인 사용자는 이벤트를 생성할 수 없다")
    @Test
    void createEvent_requiresAuthentication() throws Exception {
        mockMvc.perform(post("/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "venueId": 1,
                                  "title": "Spring Concert"
                                }
                                """))
                .andExpect(status().isUnauthorized());
    }
}
