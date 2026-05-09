package com.seatflow.seatflow.controller;

import com.seatflow.seatflow.domain.seat.SeatService;
import com.seatflow.seatflow.dto.seat.SeatCreateRequest;
import com.seatflow.seatflow.dto.seat.SeatResponse;
import com.seatflow.seatflow.global.response.ApiResponse;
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
