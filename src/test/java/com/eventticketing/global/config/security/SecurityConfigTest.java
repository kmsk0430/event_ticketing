package com.eventticketing.global.config.security;

import com.eventticketing.core.member.AdminPermission;
import com.eventticketing.core.member.Member;
import com.eventticketing.core.member.MemberRepository;
import com.eventticketing.core.member.MemberRole;
import com.eventticketing.core.member.MemberStatus;
import com.eventticketing.global.config.security.jwt.JwtTokenProvider;
import com.eventticketing.global.config.security.jwt.TokenRedisRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;
import java.util.Set;

import static org.mockito.Mockito.when;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Import(SecurityConfigTest.AdminTestConfig.class)
class SecurityConfigTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private MemberRepository memberRepository;

    @MockitoBean
    private TokenRedisRepository tokenRedisRepository;

    @DisplayName("프론트엔드 origin의 CORS preflight는 인증 없이 통과한다")
    @Test
    void corsPreflight_permitFrontendOrigin() throws Exception {
        mockMvc.perform(options("/auth/login")
                        .header("Origin", "http://localhost:3001")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3001"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
    }

    @DisplayName("비로그인 사용자가 이벤트 목록을 조회할 수 있다")
    @Test
    void getEvents_permitAll() throws Exception {
        mockMvc.perform(get("/events"))
                .andExpect(status().isOk());
    }

    @DisplayName("비로그인 사용자가 회차 좌석 조회 API까지 접근할 수 있다")
    @Test
    void getScheduleSeats_permitAll() throws Exception {
        mockMvc.perform(get("/event-schedules/999/seats"))
                .andExpect(status().isBadRequest());
    }

    @DisplayName("비로그인 사용자가 Prometheus 메트릭을 조회할 수 있다")
    @Test
    void prometheusMetrics_permitAll() throws Exception {
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk());
    }

    @DisplayName("비로그인 사용자는 일반 Actuator metrics endpoint를 조회할 수 없다")
    @Test
    void actuatorMetrics_requiresAuthentication() throws Exception {
        mockMvc.perform(get("/actuator/metrics"))
                .andExpect(status().isUnauthorized());
    }

    @DisplayName("비로그인 사용자는 이벤트를 생성할 수 없다")
    @Test
    void createEvent_requiresAuthentication() throws Exception {
        mockMvc.perform(post("/admin/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "venueId": 1,
                                  "title": "Spring Concert"
                                }
                                """))
                .andExpect(status().isUnauthorized());
    }

    @DisplayName("비로그인 사용자는 관리자 API에 접근할 수 없다")
    @Test
    void adminApi_anonymous_requiresAuthentication() throws Exception {
        mockMvc.perform(get("/admin/security-test"))
                .andExpect(status().isUnauthorized());
    }

    @DisplayName("일반 사용자는 관리자 API에 접근할 수 없다")
    @Test
    void adminApi_user_isForbidden() throws Exception {
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member(MemberRole.USER, Set.of())));
        String accessToken = jwtTokenProvider
                .createToken(1L, "user", MemberRole.USER, Set.of(), 0).accessToken();

        mockMvc.perform(get("/admin/security-test")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isForbidden());
    }

    @DisplayName("관리자는 관리자 API에 접근할 수 있다")
    @Test
    void adminApi_admin_isAllowed() throws Exception {
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member(MemberRole.ADMIN, Set.of())));
        String accessToken = jwtTokenProvider
                .createToken(1L, "admin", MemberRole.ADMIN, Set.of(), 0).accessToken();

        mockMvc.perform(get("/admin/security-test")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk());
    }

    @DisplayName("이벤트 관리 권한이 없는 관리자는 이벤트를 생성할 수 없다")
    @Test
    void createEvent_adminWithoutPermission_isForbidden() throws Exception {
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member(MemberRole.ADMIN, Set.of())));
        String accessToken = jwtTokenProvider
                .createToken(1L, "admin", MemberRole.ADMIN, Set.of(), 0).accessToken();

        mockMvc.perform(post("/admin/events")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"venueId": 999, "title": "Spring Concert"}
                                """))
                .andExpect(status().isForbidden());
    }

    @DisplayName("이벤트 관리 권한이 있는 관리자는 이벤트 생성 API를 통과한다")
    @Test
    void createEvent_adminWithPermission_isAllowed() throws Exception {
        Set<AdminPermission> permissions = Set.of(AdminPermission.EVENT_MANAGE);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member(MemberRole.ADMIN, permissions)));
        String accessToken = jwtTokenProvider
                .createToken(1L, "admin", MemberRole.ADMIN, permissions, 0).accessToken();

        mockMvc.perform(post("/admin/events")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"venueId": 999, "title": "Spring Concert"}
                                """))
                .andExpect(status().isBadRequest());
    }

    @DisplayName("복구 조회 권한만 있는 관리자는 복구를 실행할 수 없다")
    @Test
    void executeRecovery_adminWithViewOnly_isForbidden() throws Exception {
        Set<AdminPermission> permissions = Set.of(AdminPermission.PAYMENT_RECOVERY_VIEW);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member(MemberRole.ADMIN, permissions)));
        String accessToken = jwtTokenProvider
                .createToken(1L, "admin", MemberRole.ADMIN, permissions, 0).accessToken();

        mockMvc.perform(post("/admin/payments/recovery/cancelations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isForbidden());
    }

    @DisplayName("좌석 관리 권한이 없는 관리자는 좌석 가격을 변경할 수 없다")
    @Test
    void updateSeatPrice_adminWithoutPermission_isForbidden() throws Exception {
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member(MemberRole.ADMIN, Set.of())));
        String accessToken = jwtTokenProvider
                .createToken(1L, "admin", MemberRole.ADMIN, Set.of(), 0).accessToken();

        mockMvc.perform(patch("/admin/schedule-seats/1/price")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"price": 20000}
                                """))
                .andExpect(status().isForbidden());
    }

    @DisplayName("좌석 관리 권한이 있는 관리자는 구역 가격 변경 API를 통과한다")
    @Test
    void updateSectionPrice_adminWithPermission_isAllowed() throws Exception {
        Set<AdminPermission> permissions = Set.of(AdminPermission.SEAT_MANAGE);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member(MemberRole.ADMIN, permissions)));
        String accessToken = jwtTokenProvider
                .createToken(1L, "admin", MemberRole.ADMIN, permissions, 0).accessToken();

        mockMvc.perform(patch("/admin/event-schedules/999/sections/A/price")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"price": 20000}
                                """))
                .andExpect(status().isBadRequest());
    }

    @DisplayName("복구 조회 권한만 있는 관리자는 CANCEL_FAILED 수동 재개를 실행할 수 없다")
    @Test
    void resumeCancel_adminWithViewOnly_isForbidden() throws Exception {
        Set<AdminPermission> permissions = Set.of(AdminPermission.PAYMENT_RECOVERY_VIEW);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member(MemberRole.ADMIN, permissions)));
        String accessToken = jwtTokenProvider
                .createToken(1L, "admin", MemberRole.ADMIN, permissions, 0).accessToken();

        mockMvc.perform(post("/admin/payments/recovery/10/resume-cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isForbidden());
    }

    @DisplayName("복구 실행 권한만 있는 관리자는 복구 정보를 조회할 수 없다")
    @Test
    void viewRecovery_adminWithExecuteOnly_isForbidden() throws Exception {
        Set<AdminPermission> permissions = Set.of(AdminPermission.PAYMENT_RECOVERY_EXECUTE);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member(MemberRole.ADMIN, permissions)));
        String accessToken = jwtTokenProvider
                .createToken(1L, "admin", MemberRole.ADMIN, permissions, 0).accessToken();

        mockMvc.perform(get("/admin/payments/recovery/targets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .param("status", "CANCELING"))
                .andExpect(status().isForbidden());
    }

    @DisplayName("원장 조회 권한이 없는 관리자는 결제 원장을 조회할 수 없다")
    @Test
    void viewLedger_adminWithoutPermission_isForbidden() throws Exception {
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member(MemberRole.ADMIN, Set.of())));
        String accessToken = jwtTokenProvider
                .createToken(1L, "admin", MemberRole.ADMIN, Set.of(), 0).accessToken();

        mockMvc.perform(get("/admin/payment-ledger-entries")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isForbidden());
    }

    @DisplayName("원장 조회 권한이 있는 관리자는 결제 원장을 조회할 수 있다")
    @Test
    void viewLedger_adminWithPermission_isAllowed() throws Exception {
        Set<AdminPermission> permissions = Set.of(AdminPermission.PAYMENT_LEDGER_VIEW);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member(MemberRole.ADMIN, permissions)));
        String accessToken = jwtTokenProvider
                .createToken(1L, "admin", MemberRole.ADMIN, permissions, 0).accessToken();

        mockMvc.perform(get("/admin/payment-ledger-entries")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk());
    }

    @DisplayName("매출 조회 권한이 없는 관리자는 매출 집계를 조회할 수 없다")
    @Test
    void viewSales_adminWithoutPermission_isForbidden() throws Exception {
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member(MemberRole.ADMIN, Set.of())));
        String accessToken = jwtTokenProvider
                .createToken(1L, "admin", MemberRole.ADMIN, Set.of(), 0).accessToken();

        mockMvc.perform(get("/admin/sales-summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .param("from", "2026-08-01")
                        .param("to", "2026-08-31"))
                .andExpect(status().isForbidden());
    }

    @DisplayName("매출 조회 권한이 있는 관리자는 매출 집계를 조회할 수 있다")
    @Test
    void viewSales_adminWithPermission_isAllowed() throws Exception {
        Set<AdminPermission> permissions = Set.of(AdminPermission.SALES_VIEW);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member(MemberRole.ADMIN, permissions)));
        String accessToken = jwtTokenProvider
                .createToken(1L, "admin", MemberRole.ADMIN, permissions, 0).accessToken();

        mockMvc.perform(get("/admin/sales-summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .param("from", "2026-08-01")
                        .param("to", "2026-08-31"))
                .andExpect(status().isOk());
    }

    @DisplayName("대사 조회 권한이 없는 관리자는 단건 PG 대사를 실행할 수 없다")
    @Test
    void reconcilePayment_adminWithoutPermission_isForbidden() throws Exception {
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member(MemberRole.ADMIN, Set.of())));
        String accessToken = jwtTokenProvider
                .createToken(1L, "admin", MemberRole.ADMIN, Set.of(), 0).accessToken();

        mockMvc.perform(get("/admin/payments/10/reconciliation")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isForbidden());
    }

    @DisplayName("대사 조회 권한이 있는 관리자는 단건 PG 대사 API에 접근할 수 있다")
    @Test
    void reconcilePayment_adminWithPermission_passesAuthorization() throws Exception {
        Set<AdminPermission> permissions = Set.of(AdminPermission.PAYMENT_RECONCILIATION_VIEW);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member(MemberRole.ADMIN, permissions)));
        String accessToken = jwtTokenProvider
                .createToken(1L, "admin", MemberRole.ADMIN, permissions, 0).accessToken();

        mockMvc.perform(get("/admin/payments/10/reconciliation")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isBadRequest());
    }

    private Member member(MemberRole role, Set<AdminPermission> permissions) {
        return Member.builder()
                .loginId("test")
                .password("encoded")
                .name("tester")
                .phoneNumber("01011111111")
                .status(MemberStatus.ACTIVE)
                .role(role)
                .permissions(permissions)
                .tokenVersion(0)
                .build();
    }

    @TestConfiguration
    static class AdminTestConfig {

        @Bean
        AdminTestController adminTestController() {
            return new AdminTestController();
        }
    }

    @RestController
    static class AdminTestController {

        @GetMapping("/admin/security-test")
        String securityTest() {
            return "ok";
        }
    }
}
