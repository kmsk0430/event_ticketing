package com.eventticketing.admin.dto.account;

import com.eventticketing.core.member.AdminPermission;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.Set;

public record AdminCreateRequest(
        @NotBlank(message = "loginId is required") String loginId,
        @NotBlank(message = "password is required") String password,
        @NotBlank(message = "name is required") String name,
        @NotBlank(message = "phoneNumber is required") String phoneNumber,
        @NotNull(message = "permissions is required") Set<AdminPermission> permissions
) {
}
