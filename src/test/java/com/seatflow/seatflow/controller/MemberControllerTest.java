package com.seatflow.seatflow.controller;

import com.seatflow.seatflow.domain.member.MemberService;
import com.seatflow.seatflow.domain.member.MemberStatus;
import com.seatflow.seatflow.dto.member.MemberCreateRequest;
import com.seatflow.seatflow.dto.member.MemberResponse;
import com.seatflow.seatflow.dto.member.MemberUpdateRequest;
import com.seatflow.seatflow.global.config.security.jwt.JwtAuthenticationFilter;
import com.seatflow.seatflow.global.config.security.jwt.MemberPrincipal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.AfterEach;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(MemberController.class)
@AutoConfigureMockMvc(addFilters = false)
class MemberControllerTest {

    @MockitoBean
    private MemberService memberService;

    @MockitoBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Autowired
    private MockMvc mockMvc;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @DisplayName("회원 생성에 성공한다.")
    @Test
    void create_success() throws Exception {
        //given
        when(memberService.create(any(MemberCreateRequest.class)))
                .thenReturn(new MemberResponse(1L, "test1", "tester", "01011111111", MemberStatus.ACTIVE));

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

    @DisplayName("내 회원 정보 수정에 성공한다.")
    @Test
    void update_success() throws Exception {
        //given
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        when(memberService.update(org.mockito.ArgumentMatchers.eq(1L), any(MemberUpdateRequest.class)))
                .thenReturn(new MemberResponse(1L, "test1", "updated", "01022222222", MemberStatus.ACTIVE));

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

    @DisplayName("내 회원 삭제에 성공한다.")
    @Test
    void delete_success() throws Exception {
        //given
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(authenticationToken(principal));
        when(memberService.delete(1L))
                .thenReturn(new MemberResponse(1L, "test1", "tester", "01011111111", MemberStatus.DELETED));

        //when then
        mockMvc.perform(delete("/members/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1L))
                .andExpect(jsonPath("$.data.status").value("DELETED"));

        verify(memberService).delete(1L);
    }

    private UsernamePasswordAuthenticationToken authenticationToken(MemberPrincipal principal) {
        return new UsernamePasswordAuthenticationToken(principal, "access-token", principal.getAuthorities());
    }
}
