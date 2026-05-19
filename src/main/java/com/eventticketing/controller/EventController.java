package com.eventticketing.controller;

import com.eventticketing.domain.event.EventService;
import com.eventticketing.dto.event.EventCreateRequest;
import com.eventticketing.dto.event.EventResponse;
import com.eventticketing.dto.event.EventScheduleCreateRequest;
import com.eventticketing.dto.event.EventScheduleResponse;
import com.eventticketing.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class EventController {

    private final EventService eventService;

    @PostMapping("/events")
    public ApiResponse<EventResponse> create(@RequestBody @Valid EventCreateRequest request) {
        return ApiResponse.ok(eventService.create(request));
    }

    @PostMapping("/event-schedules")
    public ApiResponse<EventScheduleResponse> createSchedule(
            @RequestBody @Valid EventScheduleCreateRequest request
    ) {
        return ApiResponse.ok(eventService.createSchedule(request));
    }
}
