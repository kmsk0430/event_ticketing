package com.eventticketing.controller;

import com.eventticketing.domain.venue.VenueService;
import com.eventticketing.dto.venue.VenueCreateRequest;
import com.eventticketing.dto.venue.VenueResponse;
import com.eventticketing.dto.venue.VenueSeatBulkCreateRequest;
import com.eventticketing.dto.venue.VenueSeatCreateRequest;
import com.eventticketing.dto.venue.VenueSeatResponse;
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
public class VenueController {

    private final VenueService venueService;

    @PostMapping("/venues")
    public ApiResponse<VenueResponse> create(@RequestBody @Valid VenueCreateRequest request) {
        return ApiResponse.ok(venueService.create(request));
    }

    @PostMapping("/venues/{venueId}/seats")
    public ApiResponse<VenueSeatResponse> createSeat(
            @PathVariable Long venueId,
            @RequestBody @Valid VenueSeatCreateRequest request
    ) {
        return ApiResponse.ok(venueService.createSeat(venueId, request));
    }

    @PostMapping("/venues/{venueId}/seats/bulk")
    public ApiResponse<List<VenueSeatResponse>> createSeats(
            @PathVariable Long venueId,
            @RequestBody @Valid VenueSeatBulkCreateRequest request
    ) {
        return ApiResponse.ok(venueService.createSeats(venueId, request));
    }

    @GetMapping("/venues/{venueId}/seats")
    public ApiResponse<List<VenueSeatResponse>> getSeats(@PathVariable Long venueId) {
        return ApiResponse.ok(venueService.getSeats(venueId));
    }
}
