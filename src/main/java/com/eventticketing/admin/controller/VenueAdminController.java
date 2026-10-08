package com.eventticketing.admin.controller;

import com.eventticketing.admin.service.VenueAdminService;
import com.eventticketing.admin.dto.venue.VenueCreateRequest;
import com.eventticketing.admin.dto.venue.VenueResponse;
import com.eventticketing.admin.dto.venue.VenueSeatBulkCreateRequest;
import com.eventticketing.admin.dto.venue.VenueSeatBatchCreateRequest;
import com.eventticketing.admin.dto.venue.VenueSeatBatchDeleteRequest;
import com.eventticketing.admin.dto.venue.VenueSeatBatchUpdateRequest;
import com.eventticketing.admin.dto.venue.VenueSeatCreateRequest;
import com.eventticketing.admin.dto.venue.VenueSeatResponse;
import com.eventticketing.admin.dto.venue.VenueSeatUpdateRequest;
import com.eventticketing.admin.dto.venue.VenueUpdateRequest;
import com.eventticketing.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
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

    @GetMapping("/admin/venues")
    public ApiResponse<List<VenueResponse>> getVenues() {
        return ApiResponse.ok(venueService.getVenues());
    }

    @PatchMapping("/admin/venues/{venueId}")
    public ApiResponse<VenueResponse> update(
            @PathVariable Long venueId,
            @RequestBody @Valid VenueUpdateRequest request
    ) {
        return ApiResponse.ok(venueService.update(venueId, request));
    }

    @PatchMapping("/admin/venues/{venueId}/deactivate")
    public ApiResponse<VenueResponse> deactivate(@PathVariable Long venueId) {
        return ApiResponse.ok(venueService.deactivate(venueId));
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

    @PostMapping("/admin/venues/{venueId}/seats/batch")
    public ApiResponse<List<VenueSeatResponse>> createSeatsBatch(
            @PathVariable Long venueId,
            @RequestBody @Valid VenueSeatBatchCreateRequest request
    ) {
        return ApiResponse.ok(venueService.createSeatsBatch(venueId, request));
    }

    @PatchMapping("/admin/venues/{venueId}/seats/batch")
    public ApiResponse<List<VenueSeatResponse>> updateSeatsBatch(
            @PathVariable Long venueId,
            @RequestBody @Valid VenueSeatBatchUpdateRequest request
    ) {
        return ApiResponse.ok(venueService.updateSeatsBatch(venueId, request));
    }

    // DELETE에 본문을 싣는 것은 중간 장비가 떨어뜨릴 수 있어 POST 하위 경로로 둔다.
    @PostMapping("/admin/venues/{venueId}/seats/batch-delete")
    public ApiResponse<Integer> deleteSeatsBatch(
            @PathVariable Long venueId,
            @RequestBody @Valid VenueSeatBatchDeleteRequest request
    ) {
        return ApiResponse.ok(venueService.deleteSeatsBatch(venueId, request));
    }

    @GetMapping("/admin/venues/{venueId}/seats")
    public ApiResponse<List<VenueSeatResponse>> getSeats(@PathVariable Long venueId) {
        return ApiResponse.ok(venueService.getSeats(venueId));
    }

    @PatchMapping("/admin/venues/{venueId}/seats/{seatId}")
    public ApiResponse<VenueSeatResponse> updateSeat(
            @PathVariable Long venueId,
            @PathVariable Long seatId,
            @RequestBody @Valid VenueSeatUpdateRequest request
    ) {
        return ApiResponse.ok(venueService.updateSeat(venueId, seatId, request));
    }

    @PatchMapping("/admin/venues/{venueId}/seats/{seatId}/deactivate")
    public ApiResponse<VenueSeatResponse> deactivateSeat(
            @PathVariable Long venueId,
            @PathVariable Long seatId
    ) {
        return ApiResponse.ok(venueService.deactivateSeat(venueId, seatId));
    }
}
