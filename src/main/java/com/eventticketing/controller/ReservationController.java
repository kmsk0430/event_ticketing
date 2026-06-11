package com.eventticketing.controller;

import com.eventticketing.domain.reservation.ReservationService;
import com.eventticketing.dto.reservation.ReservationHoldRequest;
import com.eventticketing.dto.reservation.ReservationResponse;
import com.eventticketing.global.config.security.jwt.MemberPrincipal;
import com.eventticketing.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class ReservationController {

    private final ReservationService reservationService;

    @PostMapping("/reservations/hold")
    public ApiResponse<ReservationResponse> holdWithRedis(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestBody @Valid ReservationHoldRequest request
    ) {
        return ApiResponse.ok(reservationService.holdWithRedis(principal.id(), request));
    }

    @GetMapping("/reservations/me")
    public ApiResponse<List<ReservationResponse>> getMyReservations(
            @AuthenticationPrincipal MemberPrincipal principal
    ) {
        return ApiResponse.ok(reservationService.getMyReservations(principal.id()));
    }

    @GetMapping("/reservations/{reservationId}")
    public ApiResponse<ReservationResponse> getReservation(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PathVariable Long reservationId
    ) {
        return ApiResponse.ok(reservationService.getReservation(principal.id(), reservationId));
    }

    @PatchMapping("/reservations/{reservationId}/confirm")
    public ApiResponse<ReservationResponse> confirm(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PathVariable Long reservationId
    ) {
        return ApiResponse.ok(reservationService.confirm(principal.id(), reservationId));
    }

    @PatchMapping("/reservations/{reservationId}/expire")
    public ApiResponse<ReservationResponse> expire(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PathVariable Long reservationId
    ) {
        return ApiResponse.ok(reservationService.expire(principal.id(), reservationId));
    }

    @PatchMapping("/reservations/{reservationId}/cancel")
    public ApiResponse<ReservationResponse> cancel(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PathVariable Long reservationId
    ) {
        return ApiResponse.ok(reservationService.cancel(principal.id(), reservationId));
    }

    //test
    @PostMapping("/reservations/conditional/hold")
    public ApiResponse<ReservationResponse> holdWithConditionalUpdate(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestBody @Valid ReservationHoldRequest request
    ) {
        return ApiResponse.ok(reservationService.holdWithConditionalUpdate(principal.id(), request));
    }

    //test
    @PostMapping("/reservations/pessimistic/hold")
    public ApiResponse<ReservationResponse> holdWithPessimisticLock(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestBody @Valid ReservationHoldRequest request
    ) {
        return ApiResponse.ok(reservationService.holdWithPessimisticLock(principal.id(), request));
    }

}
