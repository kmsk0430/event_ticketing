package com.eventticketing.controller;

import com.eventticketing.domain.member.MemberService;
import com.eventticketing.dto.member.MemberCreateRequest;
import com.eventticketing.dto.member.MemberResponse;
import com.eventticketing.dto.member.MemberUpdateRequest;
import com.eventticketing.global.config.security.jwt.MemberPrincipal;
import com.eventticketing.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class MemberController {

    private final MemberService memberService;

    @PostMapping("/members")
    public ApiResponse<MemberResponse> create(@RequestBody @Valid MemberCreateRequest request) {

        return ApiResponse.ok(memberService.create(request));

    }

    @PatchMapping("/members/me")
    public ApiResponse<MemberResponse> update(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestBody @Valid MemberUpdateRequest request
    ) {
        return ApiResponse.ok(memberService.update(principal.memberId(), request));
    }

    @DeleteMapping("/members/me")
    public ApiResponse<MemberResponse> delete(@AuthenticationPrincipal MemberPrincipal principal) {
        return ApiResponse.ok(memberService.delete(principal.memberId()));
    }
}
