package com.eventticketing.user.controller;

import com.eventticketing.user.service.MemberService;
import com.eventticketing.user.dto.member.MemberCreateRequest;
import com.eventticketing.user.dto.member.MemberResponse;
import com.eventticketing.user.dto.member.MemberUpdateRequest;
import com.eventticketing.global.config.security.jwt.MemberPrincipal;
import com.eventticketing.global.config.security.jwt.JwtProperties;
import com.eventticketing.global.response.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

@RestController
@RequiredArgsConstructor
public class MemberController {

    private final MemberService memberService;
    private final JwtProperties jwtProperties;

    @PostMapping("/members")
    public ApiResponse<MemberResponse> create(@RequestBody @Valid MemberCreateRequest request) {

        return ApiResponse.ok(memberService.create(request));

    }

    @GetMapping("/members/me")
    public ApiResponse<MemberResponse> getMyInfo(@AuthenticationPrincipal MemberPrincipal principal) {
        return ApiResponse.ok(memberService.getMyInfo(principal.memberId()));
    }

    @PatchMapping("/members/me")
    public ApiResponse<MemberResponse> update(
            @AuthenticationPrincipal MemberPrincipal principal,
            @RequestBody @Valid MemberUpdateRequest request
    ) {
        return ApiResponse.ok(memberService.update(principal.memberId(), request));
    }

    @DeleteMapping("/members/me")
    public ApiResponse<MemberResponse> delete(
            @AuthenticationPrincipal MemberPrincipal principal,
            HttpServletResponse response
    ) {
        MemberResponse deleted = memberService.delete(principal.memberId());
        JwtProperties.RefreshTokenCookie cookieProperties = jwtProperties.refreshTokenCookie();
        ResponseCookie cookie = ResponseCookie.from(cookieProperties.name(), "")
                .httpOnly(true)
                .secure(cookieProperties.secure())
                .sameSite(cookieProperties.sameSite())
                .path(cookieProperties.path())
                .maxAge(0)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        return ApiResponse.ok(deleted);
    }
}
