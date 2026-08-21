package com.eventticketing.admin.controller;

import com.eventticketing.admin.dto.event.EventCreateRequest;
import com.eventticketing.admin.dto.event.EventResponse;
import com.eventticketing.admin.dto.event.EventScheduleCreateRequest;
import com.eventticketing.admin.dto.event.EventScheduleResponse;
import com.eventticketing.admin.service.EventAdminService;
import com.eventticketing.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class EventAdminController {

    private final EventAdminService eventAdminService;

    @PostMapping("/admin/events")
    public ApiResponse<EventResponse> create(@RequestBody @Valid EventCreateRequest request) {
        return ApiResponse.ok(eventAdminService.create(request));
    }

    @PostMapping("/admin/event-schedules")
    public ApiResponse<EventScheduleResponse> createSchedule(
            @RequestBody @Valid EventScheduleCreateRequest request
    ) {
        return ApiResponse.ok(eventAdminService.createSchedule(request));
    }
}
