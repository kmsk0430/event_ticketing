package com.seatflow.seatflow.domain.member;

import com.seatflow.seatflow.dto.member.MemberCreateRequest;
import com.seatflow.seatflow.dto.member.MemberResponse;
import com.seatflow.seatflow.dto.member.MemberUpdateRequest;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Transactional
public class MemberService {

    private final MemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;

    public MemberResponse create(MemberCreateRequest request) {

        memberRepository.findByLoginId(request.loginId())
                .ifPresent(member -> {
                    throw new IllegalArgumentException("Login id already exists.");
                });

        Member member = Member.create(
                request.loginId(),
                passwordEncoder.encode(request.password()),
                request.name(),
                request.phoneNumber()
        );
        Member savedMember = memberRepository.save(member);

        return MemberResponse.from(savedMember);
    }

    public MemberResponse update(Long memberId, MemberUpdateRequest request) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new IllegalArgumentException("Member not found."));

        member.updateProfile(passwordEncoder.encode(request.password()), request.name(), request.phoneNumber());

        return MemberResponse.from(member);
    }

    public MemberResponse delete(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new IllegalArgumentException("Member not found."));

        member.delete();

        return MemberResponse.from(member);
    }
}
