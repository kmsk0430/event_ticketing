package com.eventticketing.user.dto.member;

import com.eventticketing.core.member.Member;
import com.eventticketing.core.member.MemberRole;
import com.eventticketing.core.member.MemberStatus;

public record MemberResponse(
        Long id,
        String loginId,
        String name,
        String phoneNumber,
        MemberStatus status,
        // 프론트가 관리자 화면 노출 여부를 판단하는 데 쓴다. 접근 통제의 최종선은 서버 권한 검사다.
        MemberRole role
) {

    public static MemberResponse from(Member member) {
        return new MemberResponse(
                member.getId(),
                member.getLoginId(),
                member.getName(),
                member.getPhoneNumber(),
                member.getStatus(),
                member.getRole()
        );
    }
}
