package com.eventticketing.user.dto.member;

import jakarta.validation.constraints.NotBlank;
import lombok.Builder;

@Builder
public record MemberCreateRequest(
        @NotBlank(message = "loginId is required") String loginId,
        @NotBlank(message = "password is required") String password,
        @NotBlank(message = "name is required") String name,
        @NotBlank(message = "phoneNumber is required") String phoneNumber
) {
}
