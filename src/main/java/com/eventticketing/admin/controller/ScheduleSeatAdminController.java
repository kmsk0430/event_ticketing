package com.eventticketing.admin.controller;

import com.eventticketing.admin.dto.scheduleseat.ScheduleSeatCreateRequest;
import com.eventticketing.admin.dto.scheduleseat.ScheduleSeatResponse;
import com.eventticketing.admin.service.ScheduleSeatAdminService;
import com.eventticketing.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ScheduleSeatAdminController {

    private final ScheduleSeatAdminService scheduleSeatAdminService;

    @PostMapping("/admin/schedule-seats")
    public ApiResponse<ScheduleSeatResponse> create(@RequestBody @Valid ScheduleSeatCreateRequest request) {
        return ApiResponse.ok(scheduleSeatAdminService.create(request));
    }
}
