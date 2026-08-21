package com.eventticketing.user.controller;

import com.eventticketing.global.response.ApiResponse;
import com.eventticketing.user.dto.scheduleseat.ScheduleSeatResponse;
import com.eventticketing.user.service.ScheduleSeatQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class ScheduleSeatController {

    private final ScheduleSeatQueryService scheduleSeatQueryService;

    @GetMapping("/event-schedules/{scheduleId}/seats")
    public ApiResponse<List<ScheduleSeatResponse>> getSeats(@PathVariable Long scheduleId) {
        return ApiResponse.ok(scheduleSeatQueryService.getSeats(scheduleId));
    }
}
