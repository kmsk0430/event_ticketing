package com.eventticketing.admin.controller;

import com.eventticketing.admin.service.AdminAccountService;
import com.eventticketing.core.member.AdminPermission;
import com.eventticketing.core.member.MemberRole;
import com.eventticketing.core.member.MemberStatus;
import com.eventticketing.admin.dto.account.AdminCreateRequest;
import com.eventticketing.admin.dto.account.AdminMemberResponse;
import com.eventticketing.admin.dto.account.AdminPermissionUpdateRequest;
import com.eventticketing.global.config.security.jwt.JwtAuthenticationFilter;
import com.eventticketing.global.config.security.jwt.MemberPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AdminAccountController.class)
@AutoConfigureMockMvc(addFilters = false)
class AdminAccountControllerTest {

    @MockitoBean
    private AdminAccountService adminAccountService;

    @MockitoBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Autowired
    private MockMvc mockMvc;

    @BeforeEach
    void setUpAuthentication() {
        MemberPrincipal principal = new MemberPrincipal(1L, "master", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, "access-token", principal.getAuthorities())
        );
    }

    @DisplayName("관리자 계정을 생성한다")
    @Test
    void createAdmin_success() throws Exception {
        when(adminAccountService.createAdmin(any(), any(AdminCreateRequest.class)))
                .thenReturn(adminResponse(Set.of(AdminPermission.SEAT_MANAGE)));

        mockMvc.perform(post("/admin/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "loginId": "seat-admin",
                                  "password": "password",
                                  "name": "좌석 관리자",
                                  "phoneNumber": "01011111111",
                                  "permissions": ["SEAT_MANAGE"]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("ADMIN"))
                .andExpect(jsonPath("$.data.permissions[0]").value("SEAT_MANAGE"));

        verify(adminAccountService).createAdmin(any(), any(AdminCreateRequest.class));
    }

    @DisplayName("다른 관리자의 세부 권한을 변경한다")
    @Test
    void updatePermissions_success() throws Exception {
        when(adminAccountService.updatePermissions(any(), any(), any(AdminPermissionUpdateRequest.class)))
                .thenReturn(adminResponse(Set.of(AdminPermission.EVENT_MANAGE)));

        mockMvc.perform(patch("/admin/members/2/permissions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"permissions": ["EVENT_MANAGE"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.permissions[0]").value("EVENT_MANAGE"));

        verify(adminAccountService).updatePermissions(any(), any(), any(AdminPermissionUpdateRequest.class));
    }

    private AdminMemberResponse adminResponse(Set<AdminPermission> permissions) {
        return new AdminMemberResponse(
                2L, "admin", "관리자", "01011111111",
                MemberStatus.ACTIVE, MemberRole.ADMIN, permissions
        );
    }
}
