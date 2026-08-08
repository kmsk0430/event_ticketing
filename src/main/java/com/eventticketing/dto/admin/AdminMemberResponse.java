package com.eventticketing.dto.admin;

import com.eventticketing.domain.member.AdminPermission;
import com.eventticketing.domain.member.Member;
import com.eventticketing.domain.member.MemberRole;
import com.eventticketing.domain.member.MemberStatus;

import java.util.Set;

public record AdminMemberResponse(
        Long id,
        String loginId,
        String name,
        String phoneNumber,
        MemberStatus status,
        MemberRole role,
        Set<AdminPermission> permissions
) {
    public static AdminMemberResponse from(Member member) {
        return new AdminMemberResponse(
                member.getId(), member.getLoginId(), member.getName(), member.getPhoneNumber(),
                member.getStatus(), member.getRole(), member.getPermissions()
        );
    }
}
