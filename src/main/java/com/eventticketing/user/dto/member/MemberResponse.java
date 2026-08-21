package com.eventticketing.user.dto.member;

import com.eventticketing.core.member.Member;
import com.eventticketing.core.member.MemberStatus;

public record MemberResponse(
        Long id,
        String loginId,
        String name,
        String phoneNumber,
        MemberStatus status
) {

    public static MemberResponse from(Member member) {
        return new MemberResponse(
                member.getId(),
                member.getLoginId(),
                member.getName(),
                member.getPhoneNumber(),
                member.getStatus()
        );
    }
}
