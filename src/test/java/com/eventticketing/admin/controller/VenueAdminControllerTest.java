package com.eventticketing.admin.controller;

import com.eventticketing.admin.dto.venue.VenueSeatBatchDeleteRequest;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import com.eventticketing.admin.dto.venue.VenueSeatBatchUpdateRequest;
import com.eventticketing.admin.dto.venue.VenueSeatBatchCreateRequest;
import com.eventticketing.core.venue.VenueSeatType;
import com.eventticketing.admin.service.VenueAdminService;
import com.eventticketing.admin.dto.venue.VenueCreateRequest;
import com.eventticketing.admin.dto.venue.VenueResponse;
import com.eventticketing.admin.dto.venue.VenueSeatBulkCreateRequest;
import com.eventticketing.admin.dto.venue.VenueSeatCreateRequest;
import com.eventticketing.admin.dto.venue.VenueSeatResponse;
import com.eventticketing.global.config.security.jwt.JwtAuthenticationFilter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(VenueAdminController.class)
@AutoConfigureMockMvc(addFilters = false)
class VenueAdminControllerTest {

    @MockitoBean
    private VenueAdminService venueService;

    @MockitoBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Autowired
    private MockMvc mockMvc;

    @DisplayName("장소 생성 API 호출에 성공한다")
    @Test
    void create_success() throws Exception {
        //given
        when(venueService.create(any(VenueCreateRequest.class)))
                .thenReturn(new VenueResponse(1L, "Concert Hall A", "Seoul"));

        //when then
        mockMvc.perform(post("/admin/venues")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Concert Hall A",
                                  "address": "Seoul"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1L))
                .andExpect(jsonPath("$.data.name").value("Concert Hall A"))
                .andExpect(jsonPath("$.data.address").value("Seoul"));

        verify(venueService).create(any(VenueCreateRequest.class));
    }

    @DisplayName("장소 좌석 단건 생성 API 호출에 성공한다")
    @Test
    void createSeat_success() throws Exception {
        //given
        when(venueService.createSeat(eq(1L), any(VenueSeatCreateRequest.class)))
                .thenReturn(new VenueSeatResponse(1L, 1L, "A", "1", "1", 100, 80, VenueSeatType.NORMAL, true));

        //when then
        mockMvc.perform(post("/admin/venues/1/seats")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "section": "A",
                                  "rowName": "1",
                                  "seatNumber": "1",
                                  "x": 100,
                                  "y": 80,
                                  "seatType": "NORMAL"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1L))
                .andExpect(jsonPath("$.data.venueId").value(1L))
                .andExpect(jsonPath("$.data.section").value("A"))
                .andExpect(jsonPath("$.data.seatNumber").value("1"));

        verify(venueService).createSeat(eq(1L), any(VenueSeatCreateRequest.class));
    }

    @DisplayName("장소 좌석 벌크 생성 API 호출에 성공한다")
    @Test
    void createSeats_success() throws Exception {
        //given
        when(venueService.createSeats(eq(1L), any(VenueSeatBulkCreateRequest.class)))
                .thenReturn(List.of(
                        new VenueSeatResponse(1L, 1L, "A", "1", "1", 100, 80, VenueSeatType.NORMAL, true),
                        new VenueSeatResponse(2L, 1L, "A", "1", "2", 128, 80, VenueSeatType.NORMAL, true)
                ));

        //when then
        mockMvc.perform(post("/admin/venues/1/seats/bulk")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "section": "A",
                                  "rowName": "1",
                                  "startNumber": 1,
                                  "endNumber": 2,
                                  "startX": 100,
                                  "startY": 80,
                                  "gapX": 28,
                                  "seatType": "NORMAL"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(1L))
                .andExpect(jsonPath("$.data[1].seatNumber").value("2"));

        verify(venueService).createSeats(eq(1L), any(VenueSeatBulkCreateRequest.class));
    }

    @DisplayName("장소 좌석 목록 조회 API 호출에 성공한다")
    @Test
    void getSeats_success() throws Exception {
        //given
        when(venueService.getSeats(1L))
                .thenReturn(List.of(
                        new VenueSeatResponse(1L, 1L, "A", "1", "1", 100, 80, VenueSeatType.NORMAL, true),
                        new VenueSeatResponse(2L, 1L, "A", "1", "2", 128, 80, VenueSeatType.NORMAL, true)
                ));

        //when then
        mockMvc.perform(get("/admin/venues/1/seats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(1L))
                .andExpect(jsonPath("$.data[1].seatNumber").value("2"));

        verify(venueService).getSeats(1L);
    }

    @DisplayName("좌석 목록 원자 생성·수정 API 호출에 성공한다")
    @Test
    void seatsBatch_success() throws Exception {
        VenueSeatResponse seat = new VenueSeatResponse(10L, 1L, "A", "1", "1", 60, 80, VenueSeatType.NORMAL, true);
        when(venueService.createSeatsBatch(eq(1L), any(VenueSeatBatchCreateRequest.class))).thenReturn(List.of(seat));
        when(venueService.updateSeatsBatch(eq(1L), any(VenueSeatBatchUpdateRequest.class))).thenReturn(List.of(seat));

        mockMvc.perform(post("/admin/venues/1/seats/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "seats": [ { "section": "A", "rowName": "1", "seatNumber": "1", "x": 60, "y": 80, "seatType": "NORMAL" } ] }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(10));

        mockMvc.perform(patch("/admin/venues/1/seats/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "seats": [ { "seatId": 10, "section": "A", "rowName": "1", "seatNumber": "1", "x": 60, "y": 144, "seatType": "VIP", "active": null } ] }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(10));
    }

    @DisplayName("좌석 목록이 비어 있으면 400으로 거절한다")
    @Test
    void seatsBatch_empty_fail() throws Exception {
        mockMvc.perform(post("/admin/venues/1/seats/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"seats\": [] }"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @DisplayName("좌석 일괄 삭제 API 호출에 성공하고 빈 목록은 400이다")
    @Test
    void seatsBatchDelete() throws Exception {
        when(venueService.deleteSeatsBatch(eq(1L), any(VenueSeatBatchDeleteRequest.class))).thenReturn(2);

        mockMvc.perform(post("/admin/venues/1/seats/batch-delete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"seatIds\": [10, 11] }"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(2));
        mockMvc.perform(post("/admin/venues/1/seats/batch-delete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"seatIds\": [] }"))
                .andExpect(status().isBadRequest());
    }
}
