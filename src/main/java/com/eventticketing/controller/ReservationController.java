package com.eventticketing.controller;

import com.eventticketing.domain.reservation.ReservationService;
import com.eventticketing.dto.reservation.ReservationHoldRequest;
import com.eventticketing.dto.reservation.ReservationResponse;
import com.eventticketing.dto.reservation.ReservationSummaryResponse;
import com.eventticketing.global.config.security.jwt.MemberPrincipal;
import com.eventticketing.global.response.ApiResponse;
import com.eventticketing.global.response.PageResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ReservationController {

    private final ReservationService reservationService;

    @PostMapping("/reservations/hold")
    public ApiResponse<ReservationResponse> holdWithRedis(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestBody @Valid ReservationHoldRequest request
    ) {
        return ApiResponse.ok(reservationService.holdWithRedis(principal.memberId(), request));
    }

    @GetMapping("/reservations/me")
    public ApiResponse<PageResponse<ReservationSummaryResponse>> getMyReservations(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ApiResponse.ok(reservationService.getMyReservations(principal.memberId(), pageable));
    }

    @GetMapping("/reservations/{reservationId}")
    public ApiResponse<ReservationResponse> getReservation(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PathVariable Long reservationId
    ) {
        return ApiResponse.ok(reservationService.getReservation(principal.memberId(), reservationId));
    }

    @PatchMapping("/reservations/{reservationId}/cancel")
    public ApiResponse<ReservationResponse> cancel(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PathVariable Long reservationId
    ) {
        return ApiResponse.ok(reservationService.cancel(principal.memberId(), reservationId));
    }

    //test
    @PostMapping("/reservations/conditional/hold")
    public ApiResponse<ReservationResponse> holdWithConditionalUpdate(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestBody @Valid ReservationHoldRequest request
    ) {
        return ApiResponse.ok(reservationService.holdWithConditionalUpdate(principal.memberId(), request));
    }

    //test
    @PostMapping("/reservations/pessimistic/hold")
    public ApiResponse<ReservationResponse> holdWithPessimisticLock(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestBody @Valid ReservationHoldRequest request
    ) {
        return ApiResponse.ok(reservationService.holdWithPessimisticLock(principal.memberId(), request));
    }

}
