package com.seatflow.seatflow.dto.member;

import com.seatflow.seatflow.domain.member.Member;
import com.seatflow.seatflow.domain.member.MemberStatus;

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
