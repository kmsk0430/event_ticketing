package com.eventticketing.admin.service;

import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.global.exception.BusinessException;

import com.eventticketing.core.admin.AdminAuditAction;
import com.eventticketing.core.admin.AdminAuditLog;

import com.eventticketing.core.admin.AdminAuditAction;
import com.eventticketing.core.admin.AdminAuditLogRepository;

import com.eventticketing.core.member.AdminPermission;
import com.eventticketing.core.member.Member;
import com.eventticketing.core.member.MemberRepository;
import com.eventticketing.core.member.MemberRole;
import com.eventticketing.core.member.MemberStatus;
import com.eventticketing.admin.dto.account.AdminAuditLogResponse;
import com.eventticketing.admin.dto.account.AdminCreateRequest;
import com.eventticketing.admin.dto.account.AdminMemberResponse;
import com.eventticketing.admin.dto.account.AdminPermissionUpdateRequest;
import com.eventticketing.global.response.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional
public class AdminAccountService {

    private final MemberRepository memberRepository;
    private final AdminAuditLogRepository adminAuditLogRepository;
    private final PasswordEncoder passwordEncoder;

    public AdminMemberResponse createAdmin(Long actorMemberId, AdminCreateRequest request) {
        Member actor = requireActor(actorMemberId, AdminPermission.ADMIN_ACCOUNT_CREATE);
        validateGrantablePermissions(actor, request.permissions());
        memberRepository.findByLoginId(request.loginId()).ifPresent(member -> {
            throw new BusinessException(ErrorCode.LOGIN_ID_ALREADY_EXISTS, "Login id already exists.");
        });

        Member admin = memberRepository.save(Member.createAdmin(
                request.loginId(),
                passwordEncoder.encode(request.password()),
                request.name(),
                request.phoneNumber(),
                request.permissions()
        ));
        recordAudit(actorMemberId, admin.getId(), AdminAuditAction.ADMIN_CREATED, request.permissions());
        return AdminMemberResponse.from(admin);
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminMemberResponse> getAdmins(Long actorMemberId, Pageable pageable) {
        requireActor(actorMemberId, AdminPermission.ADMIN_ACCOUNT_VIEW);
        return PageResponse.from(memberRepository.findAllByRole(MemberRole.ADMIN, pageable)
                .map(AdminMemberResponse::from));
    }

    public AdminMemberResponse updatePermissions(
            Long actorMemberId,
            Long targetMemberId,
            AdminPermissionUpdateRequest request
    ) {
        Member actor = requireActor(actorMemberId, AdminPermission.ADMIN_ACCOUNT_UPDATE);
        if (actorMemberId.equals(targetMemberId)) {
            throw new BusinessException(ErrorCode.ADMIN_PERMISSION_NOT_ALLOWED, "Administrators cannot change their own permissions.");
        }
        validateGrantablePermissions(actor, request.permissions());

        Member target = memberRepository.findById(targetMemberId)
                .filter(member -> member.getRole() == MemberRole.ADMIN)
                .orElseThrow(() -> new BusinessException(ErrorCode.ADMIN_MEMBER_NOT_FOUND, "Admin member not found."));
        target.updateAdminPermissions(request.permissions());
        recordAudit(actorMemberId, targetMemberId, AdminAuditAction.ADMIN_PERMISSIONS_UPDATED, request.permissions());
        return AdminMemberResponse.from(target);
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminAuditLogResponse> getAuditLogs(Long actorMemberId, Pageable pageable) {
        requireActor(actorMemberId, AdminPermission.ADMIN_ACCOUNT_VIEW);
        return PageResponse.from(adminAuditLogRepository.findAll(pageable).map(AdminAuditLogResponse::from));
    }

    private Member requireActor(Long actorMemberId, AdminPermission requiredPermission) {
        Member actor = memberRepository.findById(actorMemberId)
                .filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .filter(member -> member.getRole() == MemberRole.ADMIN || member.getRole() == MemberRole.SUPER_ADMIN)
                .orElseThrow(() -> new AccessDeniedException("Admin access is required."));
        if (!actor.getPermissions().contains(requiredPermission)) {
            throw new AccessDeniedException("Required admin permission is missing.");
        }
        return actor;
    }

    private void validateGrantablePermissions(Member actor, Set<AdminPermission> permissions) {
        if (actor.getRole() == MemberRole.SUPER_ADMIN) {
            return;
        }
        if (!actor.getPermissions().containsAll(permissions)) {
            throw new AccessDeniedException("Administrators can grant only permissions they hold.");
        }
    }

    private void recordAudit(
            Long actorMemberId,
            Long targetMemberId,
            AdminAuditAction action,
            Set<AdminPermission> permissions
    ) {
        String details = permissions.stream()
                .map(Enum::name)
                .sorted()
                .collect(Collectors.joining(","));
        adminAuditLogRepository.save(AdminAuditLog.create(actorMemberId, targetMemberId, action, details));
    }
}
