package com.eventticketing.controller;

import com.eventticketing.domain.scheduleseat.ScheduleSeatService;
import com.eventticketing.dto.scheduleseat.ScheduleSeatCreateRequest;
import com.eventticketing.dto.scheduleseat.ScheduleSeatResponse;
import com.eventticketing.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class ScheduleSeatController {

    private final ScheduleSeatService scheduleSeatService;

    @PostMapping("/schedule-seats")
    public ApiResponse<ScheduleSeatResponse> create(@RequestBody @Valid ScheduleSeatCreateRequest request) {
        return ApiResponse.ok(scheduleSeatService.create(request));
    }

    @GetMapping("/event-schedules/{scheduleId}/seats")
    public ApiResponse<List<ScheduleSeatResponse>> getSeats(@PathVariable Long scheduleId) {
        return ApiResponse.ok(scheduleSeatService.getSeats(scheduleId));
    }
}
