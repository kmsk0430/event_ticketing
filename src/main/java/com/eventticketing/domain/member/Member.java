package com.eventticketing.domain.member;

import com.eventticketing.global.config.jpa.BaseEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Member extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String loginId;

    private String password;

    private String name;

    private String phoneNumber;

    @Enumerated(EnumType.STRING)
    private MemberStatus status;

    @Enumerated(EnumType.STRING)
    private MemberRole role;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "member_permission", joinColumns = @JoinColumn(name = "member_id"))
    @Column(name = "permission", nullable = false)
    @Enumerated(EnumType.STRING)
    private Set<AdminPermission> permissions = new HashSet<>();

    private long tokenVersion;

    @Builder
    private Member(
            String loginId,
            String password,
            String name,
            String phoneNumber,
            MemberStatus status,
            MemberRole role,
            Set<AdminPermission> permissions,
            long tokenVersion
    ) {
        this.loginId = loginId;
        this.password = password;
        this.name = name;
        this.phoneNumber = phoneNumber;
        this.status = status;
        this.role = role;
        this.permissions = new HashSet<>(permissions == null ? Set.of() : permissions);
        this.tokenVersion = tokenVersion;
    }

    public static Member create(String loginId, String password, String name, String phoneNumber) {
        return Member.builder()
                .loginId(loginId)
                .password(password)
                .name(name)
                .phoneNumber(phoneNumber)
                .status(MemberStatus.ACTIVE)
                .role(MemberRole.USER)
                .permissions(Set.of())
                .tokenVersion(0)
                .build();
    }

    public static Member createAdmin(
            String loginId,
            String password,
            String name,
            String phoneNumber,
            Set<AdminPermission> permissions
    ) {
        return Member.builder()
                .loginId(loginId)
                .password(password)
                .name(name)
                .phoneNumber(phoneNumber)
                .status(MemberStatus.ACTIVE)
                .role(MemberRole.ADMIN)
                .permissions(permissions)
                .tokenVersion(0)
                .build();
    }

    public MemberRole getRole() {
        return role == null ? MemberRole.USER : role;
    }

    public Set<AdminPermission> getPermissions() {
        if (getRole() == MemberRole.SUPER_ADMIN) {
            return Collections.unmodifiableSet(EnumSet.allOf(AdminPermission.class));
        }
        return Collections.unmodifiableSet(permissions == null ? Set.of() : permissions);
    }

    public void updateAdminPermissions(Set<AdminPermission> permissions) {
        if (getRole() != MemberRole.ADMIN) {
            throw new IllegalStateException("Only ADMIN permissions can be changed.");
        }
        this.permissions = new HashSet<>(permissions);
        this.tokenVersion++;
    }

    public void updateProfile(String password, String name, String phoneNumber) {
        this.password = password;
        this.name = name;
        this.phoneNumber = phoneNumber;
    }

    public void delete() {
        this.status = MemberStatus.DELETED;
    }
}
