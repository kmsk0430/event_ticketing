package com.eventticketing.user.controller;

import com.eventticketing.user.service.ReservationConcurrencyExperimentService;
import com.eventticketing.user.dto.reservation.ReservationHoldRequest;
import com.eventticketing.user.dto.reservation.ReservationResponse;
import com.eventticketing.global.config.security.jwt.MemberPrincipal;
import com.eventticketing.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Profile({"local", "test"})
@RestController
@RequiredArgsConstructor
public class ReservationExperimentController {

    private final ReservationConcurrencyExperimentService reservationConcurrencyExperimentService;

    @PostMapping("/reservations/conditional/hold")
    public ApiResponse<ReservationResponse> holdWithConditionalUpdate(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestBody @Valid ReservationHoldRequest request
    ) {
        return ApiResponse.ok(
                reservationConcurrencyExperimentService.holdWithConditionalUpdate(principal.memberId(), request));
    }

    @PostMapping("/reservations/pessimistic/hold")
    public ApiResponse<ReservationResponse> holdWithPessimisticLock(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestBody @Valid ReservationHoldRequest request
    ) {
        return ApiResponse.ok(
                reservationConcurrencyExperimentService.holdWithPessimisticLock(principal.memberId(), request));
    }
}
