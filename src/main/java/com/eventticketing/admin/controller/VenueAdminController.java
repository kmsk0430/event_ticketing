package com.eventticketing.admin.controller;

import com.eventticketing.admin.service.VenueAdminService;
import com.eventticketing.admin.dto.venue.VenueCreateRequest;
import com.eventticketing.admin.dto.venue.VenueResponse;
import com.eventticketing.admin.dto.venue.VenueSeatBulkCreateRequest;
import com.eventticketing.admin.dto.venue.VenueSeatCreateRequest;
import com.eventticketing.admin.dto.venue.VenueSeatResponse;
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
public class VenueAdminController {

    private final VenueAdminService venueService;

    @PostMapping("/admin/venues")
    public ApiResponse<VenueResponse> create(@RequestBody @Valid VenueCreateRequest request) {
        return ApiResponse.ok(venueService.create(request));
    }

    @PostMapping("/admin/venues/{venueId}/seats")
    public ApiResponse<VenueSeatResponse> createSeat(
            @PathVariable Long venueId,
            @RequestBody @Valid VenueSeatCreateRequest request
    ) {
        return ApiResponse.ok(venueService.createSeat(venueId, request));
    }

    @PostMapping("/admin/venues/{venueId}/seats/bulk")
    public ApiResponse<List<VenueSeatResponse>> createSeats(
            @PathVariable Long venueId,
            @RequestBody @Valid VenueSeatBulkCreateRequest request
    ) {
        return ApiResponse.ok(venueService.createSeats(venueId, request));
    }

    @GetMapping("/admin/venues/{venueId}/seats")
    public ApiResponse<List<VenueSeatResponse>> getSeats(@PathVariable Long venueId) {
        return ApiResponse.ok(venueService.getSeats(venueId));
    }
}
