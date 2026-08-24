package com.eventticketing.admin.controller;

import com.eventticketing.admin.dto.event.EventCreateRequest;
import com.eventticketing.admin.dto.event.EventResponse;
import com.eventticketing.admin.dto.event.EventScheduleCreateRequest;
import com.eventticketing.admin.dto.event.EventScheduleResponse;
import com.eventticketing.admin.dto.event.EventScheduleUpdateRequest;
import com.eventticketing.admin.dto.event.EventUpdateRequest;
import com.eventticketing.admin.service.EventAdminService;
import com.eventticketing.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class EventAdminController {

    private final EventAdminService eventAdminService;

    @PostMapping("/admin/events")
    public ApiResponse<EventResponse> create(@RequestBody @Valid EventCreateRequest request) {
        return ApiResponse.ok(eventAdminService.create(request));
    }

    @GetMapping("/admin/events")
    public ApiResponse<List<EventResponse>> getEvents() {
        return ApiResponse.ok(eventAdminService.getEvents());
    }

    @PatchMapping("/admin/events/{eventId}")
    public ApiResponse<EventResponse> update(
            @PathVariable Long eventId,
            @RequestBody @Valid EventUpdateRequest request
    ) {
        return ApiResponse.ok(eventAdminService.update(eventId, request));
    }

    @PatchMapping("/admin/events/{eventId}/deactivate")
    public ApiResponse<EventResponse> deactivate(@PathVariable Long eventId) {
        return ApiResponse.ok(eventAdminService.deactivate(eventId));
    }

    @PostMapping("/admin/event-schedules")
    public ApiResponse<EventScheduleResponse> createSchedule(
            @RequestBody @Valid EventScheduleCreateRequest request
    ) {
        return ApiResponse.ok(eventAdminService.createSchedule(request));
    }

    @GetMapping("/admin/events/{eventId}/schedules")
    public ApiResponse<List<EventScheduleResponse>> getSchedules(@PathVariable Long eventId) {
        return ApiResponse.ok(eventAdminService.getSchedules(eventId));
    }

    @PatchMapping("/admin/event-schedules/{scheduleId}")
    public ApiResponse<EventScheduleResponse> updateSchedule(
            @PathVariable Long scheduleId,
            @RequestBody @Valid EventScheduleUpdateRequest request
    ) {
        return ApiResponse.ok(eventAdminService.updateSchedule(scheduleId, request));
    }

    @PatchMapping("/admin/event-schedules/{scheduleId}/deactivate")
    public ApiResponse<EventScheduleResponse> deactivateSchedule(@PathVariable Long scheduleId) {
        return ApiResponse.ok(eventAdminService.deactivateSchedule(scheduleId));
    }
}
