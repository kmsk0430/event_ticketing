package com.eventticketing.admin.controller;

import com.eventticketing.admin.service.AdminAccountService;
import com.eventticketing.admin.dto.account.AdminAuditLogResponse;
import com.eventticketing.admin.dto.account.AdminCreateRequest;
import com.eventticketing.admin.dto.account.AdminMemberResponse;
import com.eventticketing.admin.dto.account.AdminPermissionUpdateRequest;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/members")
@RequiredArgsConstructor
public class AdminAccountController {

    private final AdminAccountService adminAccountService;

    @PostMapping
    public ApiResponse<AdminMemberResponse> createAdmin(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestBody @Valid AdminCreateRequest request
    ) {
        return ApiResponse.ok(adminAccountService.createAdmin(principal.memberId(), request));
    }

    @GetMapping
    public ApiResponse<PageResponse<AdminMemberResponse>> getAdmins(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ApiResponse.ok(adminAccountService.getAdmins(principal.memberId(), pageable));
    }

    @PatchMapping("/{memberId}/permissions")
    public ApiResponse<AdminMemberResponse> updatePermissions(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PathVariable Long memberId,
            @RequestBody @Valid AdminPermissionUpdateRequest request
    ) {
        return ApiResponse.ok(adminAccountService.updatePermissions(principal.memberId(), memberId, request));
    }

    @GetMapping("/audit-logs")
    public ApiResponse<PageResponse<AdminAuditLogResponse>> getAuditLogs(
            @AuthenticationPrincipal MemberPrincipal principal,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        return ApiResponse.ok(adminAccountService.getAuditLogs(principal.memberId(), pageable));
    }
}
