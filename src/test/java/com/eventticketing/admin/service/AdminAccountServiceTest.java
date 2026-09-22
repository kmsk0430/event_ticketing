package com.eventticketing.admin.service;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.core.admin.AdminAuditAction;
import com.eventticketing.core.admin.AdminAuditLog;

import com.eventticketing.core.admin.AdminAuditLogRepository;

import com.eventticketing.core.member.AdminPermission;
import com.eventticketing.core.member.Member;
import com.eventticketing.core.member.MemberRepository;
import com.eventticketing.core.member.MemberRole;
import com.eventticketing.core.member.MemberStatus;
import com.eventticketing.admin.dto.account.AdminCreateRequest;
import com.eventticketing.admin.dto.account.AdminMemberResponse;
import com.eventticketing.admin.dto.account.AdminPermissionUpdateRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ActiveProfiles("test")
@SpringBootTest
@Transactional
class AdminAccountServiceTest {

    @Autowired
    private AdminAccountService adminAccountService;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private AdminAuditLogRepository adminAuditLogRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @DisplayName("최고 관리자는 세부 권한을 가진 관리자 계정을 생성한다")
    @Test
    void createAdmin_superAdmin_success() {
        Member superAdmin = saveSuperAdmin("master");

        AdminMemberResponse response = adminAccountService.createAdmin(
                superAdmin.getId(),
                new AdminCreateRequest(
                        "seat-admin", "password", "좌석 관리자", "01011111111",
                        Set.of(AdminPermission.SEAT_MANAGE)
                )
        );

        Member saved = memberRepository.findById(response.id()).orElseThrow();
        assertThat(saved.getRole()).isEqualTo(MemberRole.ADMIN);
        assertThat(saved.getPermissions()).containsExactly(AdminPermission.SEAT_MANAGE);
        assertThat(passwordEncoder.matches("password", saved.getPassword())).isTrue();
        assertThat(adminAuditLogRepository.findAll())
                .extracting(AdminAuditLog::getAction)
                .containsExactly(AdminAuditAction.ADMIN_CREATED);
    }

    @DisplayName("일반 관리자는 자신이 보유하지 않은 권한을 부여할 수 없다")
    @Test
    void createAdmin_permissionEscalation_forbidden() {
        Member actor = memberRepository.save(Member.createAdmin(
                "account-admin", "encoded", "계정 관리자", "01011111111",
                Set.of(AdminPermission.ADMIN_ACCOUNT_CREATE)
        ));

        assertThatThrownBy(() -> adminAccountService.createAdmin(
                actor.getId(),
                new AdminCreateRequest(
                        "payment-admin", "password", "결제 관리자", "01022222222",
                        Set.of(AdminPermission.PAYMENT_RECOVERY_EXECUTE)
                )
        )).isInstanceOf(AccessDeniedException.class)
                .hasMessage("Administrators can grant only permissions they hold.");
    }

    @DisplayName("관리자 권한 변경은 토큰 버전을 증가시켜 기존 토큰을 무효화한다")
    @Test
    void updatePermissions_incrementsTokenVersion() {
        Member superAdmin = saveSuperAdmin("master");
        Member target = memberRepository.save(Member.createAdmin(
                "admin", "encoded", "관리자", "01011111111", Set.of(AdminPermission.SEAT_MANAGE)
        ));

        adminAccountService.updatePermissions(
                superAdmin.getId(),
                target.getId(),
                new AdminPermissionUpdateRequest(Set.of(AdminPermission.EVENT_MANAGE))
        );

        assertThat(target.getPermissions()).containsExactly(AdminPermission.EVENT_MANAGE);
        assertThat(target.getTokenVersion()).isEqualTo(1);
        assertThat(adminAuditLogRepository.findAll())
                .extracting(AdminAuditLog::getAction)
                .containsExactly(AdminAuditAction.ADMIN_PERMISSIONS_UPDATED);
    }

    @DisplayName("관리자는 자신의 권한을 변경할 수 없다")
    @Test
    void updateOwnPermissions_fail() {
        Member actor = memberRepository.save(Member.createAdmin(
                "admin", "encoded", "관리자", "01011111111",
                Set.of(AdminPermission.ADMIN_ACCOUNT_UPDATE)
        ));

        assertThatThrownBy(() -> adminAccountService.updatePermissions(
                actor.getId(), actor.getId(), new AdminPermissionUpdateRequest(Set.of())
        )).isInstanceOf(BusinessException.class)
                .hasMessage("Administrators cannot change their own permissions.");
    }

    private Member saveSuperAdmin(String loginId) {
        return memberRepository.save(Member.builder()
                .loginId(loginId)
                .password("encoded")
                .name("최고 관리자")
                .phoneNumber("01000000000")
                .status(MemberStatus.ACTIVE)
                .role(MemberRole.SUPER_ADMIN)
                .permissions(Set.of())
                .tokenVersion(0)
                .build());
    }
}
