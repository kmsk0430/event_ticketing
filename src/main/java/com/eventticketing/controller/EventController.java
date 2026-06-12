package com.eventticketing.controller;

import com.eventticketing.domain.event.EventService;
import com.eventticketing.dto.event.EventCreateRequest;
import com.eventticketing.dto.event.EventResponse;
import com.eventticketing.dto.event.EventScheduleCreateRequest;
import com.eventticketing.dto.event.EventScheduleResponse;
import com.eventticketing.global.response.ApiResponse;
import com.eventticketing.global.response.PageResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class EventController {

    private final EventService eventService;

    @PostMapping("/events")
    public ApiResponse<EventResponse> create(@RequestBody @Valid EventCreateRequest request) {
        return ApiResponse.ok(eventService.create(request));
    }

    @GetMapping("/events")
    public ApiResponse<PageResponse<EventResponse>> getEvents(
            @RequestParam(required = false) String title,
            @PageableDefault(size = 20, sort = "id", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ApiResponse.ok(eventService.getEvents(title, pageable));
    }

    @GetMapping("/events/{eventId}")
    public ApiResponse<EventResponse> getEvent(@PathVariable Long eventId) {
        return ApiResponse.ok(eventService.getEvent(eventId));
    }

    @GetMapping("/events/{eventId}/schedules")
    public ApiResponse<List<EventScheduleResponse>> getSchedules(
            @PathVariable Long eventId,
            @RequestParam(defaultValue = "false") boolean includeEnded
    ) {
        return ApiResponse.ok(eventService.getSchedules(eventId, includeEnded));
    }

    @PostMapping("/event-schedules")
    public ApiResponse<EventScheduleResponse> createSchedule(
            @RequestBody @Valid EventScheduleCreateRequest request
    ) {
        return ApiResponse.ok(eventService.createSchedule(request));
    }

    @GetMapping("/event-schedules/{scheduleId}")
    public ApiResponse<EventScheduleResponse> getSchedule(@PathVariable Long scheduleId) {
        return ApiResponse.ok(eventService.getSchedule(scheduleId));
    }
}
