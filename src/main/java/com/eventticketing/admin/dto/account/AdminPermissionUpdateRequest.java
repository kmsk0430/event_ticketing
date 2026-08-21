package com.eventticketing.admin.dto.account;

import com.eventticketing.core.member.AdminPermission;
import jakarta.validation.constraints.NotNull;

import java.util.Set;

public record AdminPermissionUpdateRequest(
        @NotNull(message = "permissions is required") Set<AdminPermission> permissions
) {
}
