package com.eventticketing.core.auth;

import com.eventticketing.core.member.MemberRole;
import com.eventticketing.core.member.MemberStatus;

/**
 * 살아 있는 세션의 회원 현재 상태. 인증 필터가 액세스 토큰을 받을지 판정하는 데 쓴다.
 */
public record SessionMember(MemberStatus status, MemberRole role, long tokenVersion) {
}
