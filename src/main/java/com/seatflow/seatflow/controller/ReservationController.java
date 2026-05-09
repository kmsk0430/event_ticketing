package com.seatflow.seatflow.controller;

import com.seatflow.seatflow.domain.reservation.ReservationService;
import com.seatflow.seatflow.dto.reservation.ReservationConfirmRequest;
import com.seatflow.seatflow.dto.reservation.ReservationHoldRequest;
import com.seatflow.seatflow.dto.reservation.ReservationResponse;
import com.seatflow.seatflow.global.config.security.jwt.MemberPrincipal;
import com.seatflow.seatflow.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ReservationController {

    private final ReservationService reservationService;

    @PostMapping("/reservations/conditional/hold")
    public ApiResponse<ReservationResponse> holdWithConditionalUpdate(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestBody @Valid ReservationHoldRequest request
    ) {
        return ApiResponse.ok(reservationService.holdWithConditionalUpdate(principal.id(), request));
    }

    @PostMapping("/reservations/redis/hold")
    public ApiResponse<ReservationResponse> holdWithRedis(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestBody @Valid ReservationHoldRequest request
    ) {
        return ApiResponse.ok(reservationService.holdWithRedis(principal.id(), request));
    }

    @PostMapping("/reservations/pessimistic/hold")
    public ApiResponse<ReservationResponse> holdWithPessimisticLock(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestBody @Valid ReservationHoldRequest request
    ) {
        return ApiResponse.ok(reservationService.holdWithPessimisticLock(principal.id(), request));
    }

    @PatchMapping("/reservations/{reservationId}/confirm")
    public ApiResponse<ReservationResponse> confirm(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PathVariable Long reservationId,
            @RequestBody @Valid ReservationConfirmRequest request
    ) {
        return ApiResponse.ok(reservationService.confirm(principal.id(), reservationId, request));
    }

    @PatchMapping("/reservations/{reservationId}/expire")
    public ApiResponse<ReservationResponse> expire(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PathVariable Long reservationId
    ) {
        return ApiResponse.ok(reservationService.expire(principal.id(), reservationId));
    }
}
