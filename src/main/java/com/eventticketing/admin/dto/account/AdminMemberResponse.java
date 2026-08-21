package com.eventticketing.admin.dto.account;

import com.eventticketing.core.member.AdminPermission;
import com.eventticketing.core.member.Member;
import com.eventticketing.core.member.MemberRole;
import com.eventticketing.core.member.MemberStatus;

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
