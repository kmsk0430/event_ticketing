package com.eventticketing.user.controller;

import com.eventticketing.global.response.ApiResponse;
import com.eventticketing.global.response.PageResponse;
import com.eventticketing.user.dto.event.EventResponse;
import com.eventticketing.user.dto.event.EventScheduleResponse;
import com.eventticketing.user.service.EventQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class EventController {

    private final EventQueryService eventQueryService;

    @GetMapping("/events")
    public ApiResponse<PageResponse<EventResponse>> getEvents(
            @RequestParam(required = false) String title,
            @PageableDefault(size = 20, sort = "id", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ApiResponse.ok(eventQueryService.getEvents(title, pageable));
    }

    @GetMapping("/events/{eventId}")
    public ApiResponse<EventResponse> getEvent(@PathVariable Long eventId) {
        return ApiResponse.ok(eventQueryService.getEvent(eventId));
    }

    @GetMapping("/events/{eventId}/schedules")
    public ApiResponse<List<EventScheduleResponse>> getSchedules(
            @PathVariable Long eventId,
            @RequestParam(defaultValue = "false") boolean includeEnded
    ) {
        return ApiResponse.ok(eventQueryService.getSchedules(eventId, includeEnded));
    }

    @GetMapping("/event-schedules/{scheduleId}")
    public ApiResponse<EventScheduleResponse> getSchedule(@PathVariable Long scheduleId) {
        return ApiResponse.ok(eventQueryService.getSchedule(scheduleId));
    }
}
