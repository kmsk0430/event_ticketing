package com.eventticketing.user.controller;

import com.eventticketing.user.service.MemberService;
import com.eventticketing.core.member.MemberRole;
import com.eventticketing.core.member.MemberStatus;
import com.eventticketing.user.dto.member.MemberCreateRequest;
import com.eventticketing.user.dto.member.MemberResponse;
import com.eventticketing.user.dto.member.MemberUpdateRequest;
import com.eventticketing.global.config.security.jwt.JwtAuthenticationFilter;
import com.eventticketing.global.config.security.jwt.MemberPrincipal;
import com.eventticketing.global.config.security.jwt.JwtProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;

@WebMvcTest(MemberController.class)
@AutoConfigureMockMvc(addFilters = false)
class MemberControllerTest {

    @MockitoBean
    private MemberService memberService;

    @MockitoBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @MockitoBean
    private JwtProperties jwtProperties;

    @Autowired
    private MockMvc mockMvc;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @DisplayName("회원 생성 API 호출에 성공한다")
    @Test
    void create_success() throws Exception {
        //given
        when(memberService.create(any(MemberCreateRequest.class)))
                .thenReturn(new MemberResponse(1L, "test1", "tester", "01011111111", MemberStatus.ACTIVE, MemberRole.USER));

        //when then
        mockMvc.perform(post("/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "loginId": "test1",
                                  "password": "1111",
                                  "name": "tester",
                                  "phoneNumber": "01011111111"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1L))
                .andExpect(jsonPath("$.data.loginId").value("test1"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        verify(memberService).create(any(MemberCreateRequest.class));
    }

    @DisplayName("회원 수정 API 호출에 성공한다")
    @Test
    void update_success() throws Exception {
        //given
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        when(memberService.update(org.mockito.ArgumentMatchers.eq(1L), any(MemberUpdateRequest.class)))
                .thenReturn(new MemberResponse(1L, "test1", "updated", "01022222222", MemberStatus.ACTIVE, MemberRole.USER));

        //when then
        mockMvc.perform(patch("/members/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "password": "2222",
                                  "name": "updated",
                                  "phoneNumber": "01022222222"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1L))
                .andExpect(jsonPath("$.data.name").value("updated"));

        verify(memberService).update(org.mockito.ArgumentMatchers.eq(1L), any(MemberUpdateRequest.class));
    }

    @DisplayName("회원 삭제 API 호출에 성공한다")
    @Test
    void delete_success() throws Exception {
        //given
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        when(memberService.delete(1L))
                .thenReturn(new MemberResponse(1L, "test1", "tester", "01011111111", MemberStatus.DELETED, MemberRole.USER));
        when(jwtProperties.refreshTokenCookie())
                .thenReturn(new JwtProperties.RefreshTokenCookie("refreshToken", "/api/auth", false, "Lax"));

        //when then
        mockMvc.perform(delete("/members/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1L))
                .andExpect(jsonPath("$.data.status").value("DELETED"))
                .andExpect(header().string(HttpHeaders.SET_COOKIE,
                        org.hamcrest.Matchers.containsString("Max-Age=0")));

        verify(memberService).delete(1L);
    }

    @DisplayName("내 정보 조회에 성공하고 역할이 포함된다")
    @Test
    void getMyInfo_success() throws Exception {
        //given
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        when(memberService.getMyInfo(1L))
                .thenReturn(new MemberResponse(1L, "test1", "tester", "01011111111", MemberStatus.ACTIVE, MemberRole.ADMIN));

        //when then
        mockMvc.perform(get("/members/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1L))
                .andExpect(jsonPath("$.data.loginId").value("test1"))
                .andExpect(jsonPath("$.data.role").value("ADMIN"));

        verify(memberService).getMyInfo(1L);
    }

    private UsernamePasswordAuthenticationToken authenticationToken(MemberPrincipal principal) {
        return new UsernamePasswordAuthenticationToken(principal, "access-token", principal.getAuthorities());
    }
}
