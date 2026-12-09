package com.eventticketing.user.service;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;
import com.eventticketing.core.member.Member;
import com.eventticketing.core.member.MemberRole;
import com.eventticketing.core.member.MemberStatus;

import com.eventticketing.core.member.MemberRepository;

import com.eventticketing.user.dto.member.MemberCreateRequest;
import com.eventticketing.user.dto.member.MemberResponse;
import com.eventticketing.user.dto.member.MemberUpdateRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import com.eventticketing.core.auth.RefreshSession;
import com.eventticketing.core.auth.RefreshSessionRepository;
import com.eventticketing.global.config.security.jwt.TokenRedisRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;

@ActiveProfiles("test")
@Transactional
@SpringBootTest
public class MemberServiceTest {

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private MemberService memberService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private RefreshSessionRepository refreshSessionRepository;

    @MockitoBean
    private TokenRedisRepository tokenRedisRepository;

    @DisplayName("회원 생성에 성공한다")
    @Test
    void memberCreate_success() {
        //given
        MemberCreateRequest request = MemberCreateRequest.builder()
                .loginId("test")
                .password("1234")
                .name("test")
                .phoneNumber("01011111111")
                .build();

        //when
        MemberResponse response = memberService.create(request);

        //then
        Member member = memberRepository.findAll().get(0);

        assertThat(member).isNotNull();
        assertThat(member.getName()).isEqualTo("test");
        assertThat(member.getRole()).isEqualTo(MemberRole.USER);
        assertThat(response.id()).isEqualTo(member.getId());
        assertThat(response.loginId()).isEqualTo("test");
        assertThat(response.name()).isEqualTo("test");

    }

    @DisplayName("중복 로그인 아이디이면 회원 생성에 실패한다")
    @Test
    void memberCreate_fail() {
        //given
        MemberCreateRequest request = MemberCreateRequest.builder()
                .loginId("test")
                .password("1234")
                .name("test")
                .phoneNumber("01011111111")
                .build();

        //when
        memberService.create(request);

        //then
        assertThatThrownBy(() -> memberService.create(request))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.LOGIN_ID_ALREADY_EXISTS);

    }

    @DisplayName("DB unique 제약이 중복 로그인 아이디 저장을 차단한다")
    @Test
    void memberCreate_databaseUniqueConstraint() {
        memberRepository.saveAndFlush(Member.create("database-unique", "encoded", "one", "01011111111"));

        assertThatThrownBy(() -> memberRepository.saveAndFlush(
                Member.create("database-unique", "encoded", "two", "01022222222")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @DisplayName("회원 수정에 성공한다")
    @Test
    void memberUpdate_success() {
        //given
        MemberResponse created = memberService.create(MemberCreateRequest.builder()
                .loginId("test")
                .password("1234")
                .name("test")
                .phoneNumber("01011111111")
                .build());
        MemberUpdateRequest request = MemberUpdateRequest.builder()
                .password("5678")
                .name("updated")
                .phoneNumber("01022222222")
                .build();

        //when
        MemberResponse response = memberService.update(created.id(), request);

        //then
        Member member = memberRepository.findById(created.id()).orElseThrow();

        assertThat(passwordEncoder.matches("5678", member.getPassword())).isTrue();
        assertThat(member.getName()).isEqualTo("updated");
        assertThat(member.getPhoneNumber()).isEqualTo("01022222222");
        assertThat(response.id()).isEqualTo(created.id());
        assertThat(response.loginId()).isEqualTo("test");
        assertThat(response.name()).isEqualTo("updated");
        assertThat(response.phoneNumber()).isEqualTo("01022222222");
    }

    @DisplayName("존재하지 않는 회원 수정은 실패한다")
    @Test
    void memberUpdate_missingMember_fail() {
        //given
        MemberUpdateRequest request = MemberUpdateRequest.builder()
                .password("5678")
                .name("updated")
                .phoneNumber("01022222222")
                .build();

        //when & then
        assertThatThrownBy(() -> memberService.update(1000L, request))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.MEMBER_NOT_FOUND);
    }

    @DisplayName("회원 삭제에 성공한다")
    @Test
    void memberDelete_success() {
        //given
        MemberResponse created = memberService.create(MemberCreateRequest.builder()
                .loginId("test")
                .password("1234")
                .name("test")
                .phoneNumber("01011111111")
                .build());

        refreshSessionRepository.save(RefreshSession.start(created.id(), "session-a", LocalDateTime.now().plusDays(30)));
        refreshSessionRepository.save(RefreshSession.start(created.id(), "session-b", LocalDateTime.now().plusDays(30)));

        //when
        MemberResponse response = memberService.delete(created.id());

        //then
        Member member = memberRepository.findById(created.id()).orElseThrow();

        assertThat(member.getStatus()).isEqualTo(MemberStatus.DELETED);
        assertThat(response.id()).isEqualTo(created.id());
        assertThat(response.status()).isEqualTo(MemberStatus.DELETED);
        verify(tokenRedisRepository).revokeMember(created.id(), 1_800_000L);
        // 모든 기기의 리프레시 세션이 지워지고, 같은 트랜잭션의 탈퇴 상태 변경도 유실되지 않는다.
        assertThat(refreshSessionRepository.findAll())
                .noneMatch(session -> session.getMemberId().equals(created.id()));
    }

    @DisplayName("존재하지 않는 회원 삭제는 실패한다")
    @Test
    void memberDelete_missingMember_fail() {
        //when & then
        assertThatThrownBy(() -> memberService.delete(1000L))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.MEMBER_NOT_FOUND);
    }


    @DisplayName("내 정보 조회는 역할을 포함해 반환한다")
    @Test
    void getMyInfo_success() {
        MemberResponse created = memberService.create(new MemberCreateRequest("myinfo1", "password1234", "tester", "01099999999"));

        MemberResponse response = memberService.getMyInfo(created.id());

        assertThat(response.loginId()).isEqualTo("myinfo1");
        assertThat(response.role()).isEqualTo(MemberRole.USER);
    }

    @DisplayName("존재하지 않는 회원의 내 정보 조회는 실패한다")
    @Test
    void getMyInfo_notFound_fail() {
        assertThatThrownBy(() -> memberService.getMyInfo(999999L))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.MEMBER_NOT_FOUND);
    }
}
