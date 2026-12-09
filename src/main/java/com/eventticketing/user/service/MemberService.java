package com.eventticketing.user.service;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.core.member.Member;

import com.eventticketing.core.member.MemberRepository;
import com.eventticketing.core.auth.RefreshSessionRepository;

import com.eventticketing.user.dto.member.MemberCreateRequest;
import com.eventticketing.user.dto.member.MemberResponse;
import com.eventticketing.user.dto.member.MemberUpdateRequest;
import com.eventticketing.global.config.security.jwt.JwtProperties;
import com.eventticketing.global.config.security.jwt.TokenRedisRepository;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Transactional
public class MemberService {

    private final MemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenRedisRepository tokenRedisRepository;
    private final JwtProperties jwtProperties;
    private final RefreshSessionRepository refreshSessionRepository;

    public MemberResponse create(MemberCreateRequest request) {

        memberRepository.findByLoginId(request.loginId())
                .ifPresent(member -> {
                    throw new BusinessException(ErrorCode.LOGIN_ID_ALREADY_EXISTS);
                });

        Member member = Member.create(
                request.loginId(),
                passwordEncoder.encode(request.password()),
                request.name(),
                request.phoneNumber()
        );
        Member savedMember;
        try {
            savedMember = memberRepository.saveAndFlush(member);
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(ErrorCode.LOGIN_ID_ALREADY_EXISTS, exception);
        }

        return MemberResponse.from(savedMember);
    }

    public MemberResponse getMyInfo(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));

        return MemberResponse.from(member);
    }

    public MemberResponse update(Long memberId, MemberUpdateRequest request) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));

        member.updateProfile(passwordEncoder.encode(request.password()), request.name(), request.phoneNumber());

        return MemberResponse.from(member);
    }

    public MemberResponse delete(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));

        // 이미 발급된 액세스 토큰은 Redis 표시로 남은 수명 동안 막고, 리프레시 세션은 모든 기기분을 지운다.
        tokenRedisRepository.revokeMember(memberId, jwtProperties.accessTokenExpiration().toMillis());
        member.delete();
        refreshSessionRepository.deleteByMemberId(memberId);

        return MemberResponse.from(member);
    }
}
