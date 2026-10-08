package com.eventticketing.admin.controller;

import com.eventticketing.admin.dto.scheduleseat.ScheduleSeatCreateRequest;
import com.eventticketing.admin.dto.scheduleseat.ScheduleSeatResponse;
import com.eventticketing.admin.dto.scheduleseat.SeatPriceUpdateRequest;
import com.eventticketing.admin.dto.scheduleseat.SectionPriceUpdateResponse;
import com.eventticketing.admin.service.AdminAuditService;
import com.eventticketing.admin.service.ScheduleSeatAdminService;
import com.eventticketing.global.config.security.jwt.MemberPrincipal;
import com.eventticketing.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ScheduleSeatAdminController {

    private final ScheduleSeatAdminService scheduleSeatAdminService;
    private final AdminAuditService adminAuditService;

    @GetMapping("/admin/event-schedules/{scheduleId}/seats")
    public ApiResponse<java.util.List<ScheduleSeatResponse>> getSeats(@PathVariable Long scheduleId) {
        return ApiResponse.ok(scheduleSeatAdminService.getSeats(scheduleId));
    }

    @PostMapping("/admin/schedule-seats")
    public ApiResponse<ScheduleSeatResponse> create(@RequestBody @Valid ScheduleSeatCreateRequest request) {
        return ApiResponse.ok(scheduleSeatAdminService.create(request));
    }

    /**
     * 회차의 한 구역 좌석 가격을 일괄 변경한다. AVAILABLE 좌석만 바뀌며 건너뛴 수를 함께 반환한다.
     * 가격은 돈에 닿는 관리자 행위라 감사 로그를 남긴다.
     */
    @PatchMapping("/admin/event-schedules/{scheduleId}/sections/{section}/price")
    public ApiResponse<SectionPriceUpdateResponse> updateSectionPrice(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PathVariable Long scheduleId,
            @PathVariable String section,
            @RequestBody @Valid SeatPriceUpdateRequest request
    ) {
        SectionPriceUpdateResponse result =
                scheduleSeatAdminService.updateSectionPrice(scheduleId, section, request.price());
        adminAuditService.recordSeatPriceUpdate(
                principal.memberId(),
                "scheduleId=%d,section=%s,price=%d,updated=%d,skipped=%d".formatted(
                        scheduleId, section, request.price(), result.updatedCount(), result.skippedCount())
        );
        return ApiResponse.ok(result);
    }

    /**
     * 회차 좌석 한 개의 가격을 변경한다. AVAILABLE이 아닌 좌석은 거절한다.
     */
    @PatchMapping("/admin/schedule-seats/{scheduleSeatId}/price")
    public ApiResponse<ScheduleSeatResponse> updateSeatPrice(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PathVariable Long scheduleSeatId,
            @RequestBody @Valid SeatPriceUpdateRequest request
    ) {
        ScheduleSeatResponse result = scheduleSeatAdminService.updateSeatPrice(scheduleSeatId, request.price());
        adminAuditService.recordSeatPriceUpdate(
                principal.memberId(),
                "scheduleSeatId=%d,price=%d".formatted(scheduleSeatId, request.price())
        );
        return ApiResponse.ok(result);
    }
}
