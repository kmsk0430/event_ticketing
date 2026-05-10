package com.eventticketing.controller;

import com.eventticketing.domain.seat.SeatService;
import com.eventticketing.dto.seat.SeatCreateRequest;
import com.eventticketing.dto.seat.SeatResponse;
import com.eventticketing.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class SeatController {

    private final SeatService seatService;

    @PostMapping("/seats")
    public ApiResponse<SeatResponse> create(@RequestBody @Valid SeatCreateRequest request) {
        return ApiResponse.ok(seatService.create(request));
    }
}
