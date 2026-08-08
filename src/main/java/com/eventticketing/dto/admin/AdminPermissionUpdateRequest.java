package com.eventticketing.dto.admin;

import com.eventticketing.domain.member.AdminPermission;
import jakarta.validation.constraints.NotNull;

import java.util.Set;

public record AdminPermissionUpdateRequest(
        @NotNull(message = "permissions is required") Set<AdminPermission> permissions
) {
}
