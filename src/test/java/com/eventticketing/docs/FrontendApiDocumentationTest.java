package com.eventticketing.docs;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;
import com.eventticketing.user.controller.EventController;
import com.eventticketing.user.service.EventQueryService;
import com.eventticketing.user.service.ScheduleSeatQueryService;
import com.eventticketing.user.controller.ScheduleSeatController;

import com.eventticketing.user.controller.AuthController;
import com.eventticketing.user.controller.MemberController;
import com.eventticketing.user.controller.PaymentController;
import com.eventticketing.user.controller.ReservationController;
import com.eventticketing.core.auth.AuthService;
import com.eventticketing.user.service.MemberService;
import com.eventticketing.core.member.MemberRole;
import com.eventticketing.core.member.MemberStatus;
import com.eventticketing.user.service.PaymentConfirmOutcome;
import com.eventticketing.core.payment.PaymentProvider;
import com.eventticketing.user.service.PaymentQueryService;
import com.eventticketing.user.service.PaymentRefundOutcome;
import com.eventticketing.user.service.PaymentService;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.user.service.ReservationService;
import com.eventticketing.user.service.ReservationConcurrencyExperimentService;
import com.eventticketing.core.reservation.ReservationStatus;
import com.eventticketing.core.scheduleseat.ScheduleSeatStatus;
import com.eventticketing.core.venue.VenueSeatType;
import com.eventticketing.core.auth.dto.AuthToken;
import com.eventticketing.core.auth.dto.LoginRequest;
import com.eventticketing.core.auth.dto.TokenReissueRequest;
import com.eventticketing.user.dto.event.EventResponse;
import com.eventticketing.user.dto.event.EventScheduleResponse;
import com.eventticketing.user.dto.member.MemberCreateRequest;
import com.eventticketing.user.dto.member.MemberResponse;
import com.eventticketing.user.dto.member.MemberUpdateRequest;
import com.eventticketing.core.payment.PaymentConfirmRequest;
import com.eventticketing.user.dto.payment.PaymentReadyRequest;
import com.eventticketing.user.dto.payment.PaymentReadyResponse;
import com.eventticketing.user.dto.payment.PaymentRefundRequest;
import com.eventticketing.user.dto.payment.PaymentResponse;
import com.eventticketing.user.dto.payment.PaymentSummaryResponse;
import com.eventticketing.user.dto.reservation.ReservationHoldRequest;
import com.eventticketing.user.dto.reservation.ReservationResponse;
import com.eventticketing.user.dto.reservation.ReservationSummaryResponse;
import com.eventticketing.user.dto.scheduleseat.ScheduleSeatResponse;
import com.eventticketing.global.config.security.jwt.JwtAuthenticationFilter;
import com.eventticketing.global.exception.AuthException;
import com.eventticketing.global.config.security.jwt.JwtProperties;
import com.eventticketing.global.config.security.jwt.MemberPrincipal;
import com.eventticketing.global.response.PageResponse;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.restdocs.AutoConfigureRestDocs;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.restdocs.mockmvc.MockMvcRestDocumentation.document;
import static org.springframework.restdocs.operation.preprocess.Preprocessors.prettyPrint;
import static org.springframework.restdocs.operation.preprocess.Preprocessors.preprocessRequest;
import static org.springframework.restdocs.operation.preprocess.Preprocessors.preprocessResponse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

@WebMvcTest({
        AuthController.class,
        MemberController.class,
        EventController.class,
        ScheduleSeatController.class,
        ReservationController.class,
        PaymentController.class
})
@AutoConfigureMockMvc(addFilters = false)
@AutoConfigureRestDocs(uriScheme = "http", uriHost = "localhost", uriPort = 8080)
class FrontendApiDocumentationTest {

    private static final String API_CONTEXT_PATH = "/api";
    private static final String ACCESS_TOKEN = "access-token";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private MemberService memberService;

    @MockitoBean
    private EventQueryService eventService;

    @MockitoBean
    private ScheduleSeatQueryService scheduleSeatService;

    @MockitoBean
    private ReservationService reservationService;

    @MockitoBean
    private ReservationConcurrencyExperimentService reservationConcurrencyExperimentService;

    @MockitoBean
    private PaymentService paymentService;

    @MockitoBean
    private PaymentQueryService paymentQueryService;

    @MockitoBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void authLogin() throws Exception {
        when(authService.login(any(LoginRequest.class)))
                .thenReturn(new AuthToken("Bearer", ACCESS_TOKEN, "refresh-token", 1800L));

        mockMvc.perform(apiPost("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "loginId": "test1",
                                  "password": "password1234",
                                  "rememberMe": true
                                }
                                """))
                .andExpect(status().isOk())
                .andDo(document("auth-login", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void authReissue() throws Exception {
        when(authService.reissue(any(TokenReissueRequest.class)))
                .thenReturn(new AuthToken("Bearer", "new-access-token", "new-refresh-token", 1800L));

        mockMvc.perform(apiPost("/auth/reissue")
                        .cookie(new Cookie("refreshToken", "refresh-token")))
                .andExpect(status().isOk())
                .andDo(document("auth-reissue", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void authLogout() throws Exception {
        authenticate();

        mockMvc.perform(apiPost("/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ACCESS_TOKEN))
                .andExpect(status().isOk())
                .andDo(document("auth-logout", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void memberCreate() throws Exception {
        when(memberService.create(any(MemberCreateRequest.class)))
                .thenReturn(memberResponse(MemberStatus.ACTIVE));

        mockMvc.perform(apiPost("/members")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "loginId": "test1",
                                  "password": "password1234",
                                  "name": "홍길동",
                                  "phoneNumber": "01012345678"
                                }
                                """))
                .andExpect(status().isOk())
                .andDo(document("member-create", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void memberMe() throws Exception {
        authenticate();
        when(memberService.getMyInfo(1L)).thenReturn(memberResponse(MemberStatus.ACTIVE));

        mockMvc.perform(apiGet("/members/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ACCESS_TOKEN))
                .andExpect(status().isOk())
                .andDo(document("member-me", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void memberUpdate() throws Exception {
        authenticate();
        when(memberService.update(eq(1L), any(MemberUpdateRequest.class)))
                .thenReturn(new MemberResponse(1L, "test1", "김길동", "01087654321", MemberStatus.ACTIVE, MemberRole.USER));

        mockMvc.perform(apiPatch("/members/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ACCESS_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "password": "newPassword1234",
                                  "name": "김길동",
                                  "phoneNumber": "01087654321"
                                }
                                """))
                .andExpect(status().isOk())
                .andDo(document("member-update", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void memberDelete() throws Exception {
        authenticate();
        when(memberService.delete(1L)).thenReturn(memberResponse(MemberStatus.DELETED));

        mockMvc.perform(apiDelete("/members/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ACCESS_TOKEN))
                .andExpect(status().isOk())
                .andDo(document("member-delete", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void eventList() throws Exception {
        when(eventService.getEvents(isNull(), any(Pageable.class)))
                .thenReturn(new PageResponse<>(List.of(eventResponse()), 0, 20, 1L, 1, false));

        mockMvc.perform(apiGet("/events?page=0&size=20"))
                .andExpect(status().isOk())
                .andDo(document("event-list", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void eventDetail() throws Exception {
        when(eventService.getEvent(1L)).thenReturn(eventResponse());

        mockMvc.perform(apiGet("/events/1"))
                .andExpect(status().isOk())
                .andDo(document("event-detail", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void eventScheduleList() throws Exception {
        when(eventService.getSchedules(1L, false)).thenReturn(List.of(scheduleResponse()));

        mockMvc.perform(apiGet("/events/1/schedules?includeEnded=false"))
                .andExpect(status().isOk())
                .andDo(document("event-schedule-list", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void eventScheduleDetail() throws Exception {
        when(eventService.getSchedule(10L)).thenReturn(scheduleResponse());

        mockMvc.perform(apiGet("/event-schedules/10"))
                .andExpect(status().isOk())
                .andDo(document("event-schedule-detail", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void scheduleSeatList() throws Exception {
        when(scheduleSeatService.getSeats(10L)).thenReturn(List.of(scheduleSeatResponse()));

        mockMvc.perform(apiGet("/event-schedules/10/seats"))
                .andExpect(status().isOk())
                .andDo(document("schedule-seat-list", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void reservationHold() throws Exception {
        authenticate();
        when(reservationService.holdWithRedis(eq(1L), any(ReservationHoldRequest.class)))
                .thenReturn(reservationResponse(ReservationStatus.HOLD));

        mockMvc.perform(apiPost("/reservations/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ACCESS_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "scheduleId": 10,
                                  "scheduleSeatId": 100
                                }
                                """))
                .andExpect(status().isOk())
                .andDo(document("reservation-hold", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void reservationHolds() throws Exception {
        authenticate();
        when(reservationService.getMyHolds(1L, 10L))
                .thenReturn(List.of(reservationSummaryResponse(ReservationStatus.HOLD)));

        mockMvc.perform(apiGet("/reservations/me/holds?scheduleId=10")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ACCESS_TOKEN))
                .andExpect(status().isOk())
                .andDo(document("reservation-holds", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void reservationList() throws Exception {
        authenticate();
        when(reservationService.getMyReservations(eq(1L), any(Pageable.class)))
                .thenReturn(new PageResponse<>(
                        List.of(reservationSummaryResponse(ReservationStatus.HOLD)), 0, 20, 1L, 1, false));

        mockMvc.perform(apiGet("/reservations/me?page=0&size=20")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ACCESS_TOKEN))
                .andExpect(status().isOk())
                .andDo(document("reservation-list", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void reservationDetail() throws Exception {
        authenticate();
        when(reservationService.getReservation(1L, 1000L))
                .thenReturn(reservationResponse(ReservationStatus.HOLD));

        mockMvc.perform(apiGet("/reservations/1000")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ACCESS_TOKEN))
                .andExpect(status().isOk())
                .andDo(document("reservation-detail", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void reservationCancel() throws Exception {
        authenticate();
        when(reservationService.cancel(1L, 1000L))
                .thenReturn(reservationResponse(ReservationStatus.CANCELED));

        mockMvc.perform(apiPatch("/reservations/1000/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ACCESS_TOKEN))
                .andExpect(status().isOk())
                .andDo(document("reservation-cancel", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void paymentReady() throws Exception {
        authenticate();
        when(paymentService.ready(eq(1L), any(PaymentReadyRequest.class)))
                .thenReturn(paymentReadyResponse());

        mockMvc.perform(apiPost("/payments/toss/ready")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ACCESS_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reservationId": 1000
                                }
                                """))
                .andExpect(status().isOk())
                .andDo(document("payment-ready", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void paymentConfirm() throws Exception {
        authenticate();
        when(paymentService.confirm(eq(1L), any(PaymentConfirmRequest.class)))
                .thenReturn(new PaymentConfirmOutcome(paymentResponse(PaymentStatus.APPROVED), true));

        mockMvc.perform(apiPost("/payments/toss/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ACCESS_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "paymentKey": "payment-key",
                                  "orderId": "reservation-1000-order",
                                  "amount": 10000
                                }
                                """))
                .andExpect(status().isOk())
                .andDo(document("payment-confirm", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void paymentRefund() throws Exception {
        authenticate();
        when(paymentService.refund(eq(1L), eq(1000L)))
                .thenReturn(new PaymentRefundOutcome(paymentResponse(PaymentStatus.CANCELED), true));

        mockMvc.perform(apiPost("/payments/toss/refund")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ACCESS_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reservationId": 1000
                                }
                                """))
                .andExpect(status().isOk())
                .andDo(document("payment-refund", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void paymentList() throws Exception {
        authenticate();
        when(paymentQueryService.getMyPayments(eq(1L), any(Pageable.class)))
                .thenReturn(new PageResponse<>(
                        List.of(paymentSummaryResponse(PaymentStatus.APPROVED)), 0, 20, 1L, 1, false));

        mockMvc.perform(apiGet("/payments/me?page=0&size=20")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ACCESS_TOKEN))
                .andExpect(status().isOk())
                .andDo(document("payment-list", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void paymentDetail() throws Exception {
        authenticate();
        when(paymentQueryService.getPayment(1L, 2000L))
                .thenReturn(paymentResponse(PaymentStatus.APPROVED));

        mockMvc.perform(apiGet("/payments/2000")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ACCESS_TOKEN))
                .andExpect(status().isOk())
                .andDo(document("payment-detail", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void errorNotFound() throws Exception {
        authenticate();
        when(reservationService.getReservation(1L, 9999L))
                .thenThrow(new BusinessException(ErrorCode.RESERVATION_NOT_FOUND));

        mockMvc.perform(apiGet("/reservations/9999")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ACCESS_TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESERVATION_NOT_FOUND"))
                .andExpect(jsonPath("$.status").value("NOT_FOUND"))
                .andDo(document("error-not-found", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void errorUnauthorized() throws Exception {
        when(authService.login(any(LoginRequest.class)))
                .thenThrow(new AuthException(ErrorCode.LOGIN_FAILED, "Invalid login id or password."));

        mockMvc.perform(apiPost("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "loginId": "test1",
                                  "password": "wrong-password",
                                  "rememberMe": false
                                }
                                """))
                .andExpect(status().isUnauthorized())
                .andDo(document("error-unauthorized", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    @Test
    void errorConflict() throws Exception {
        authenticate();
        when(reservationService.holdWithRedis(eq(1L), any(ReservationHoldRequest.class)))
                .thenThrow(new BusinessException(ErrorCode.SCHEDULE_SEAT_NOT_AVAILABLE));

        mockMvc.perform(apiPost("/reservations/hold")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ACCESS_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "scheduleId": 10,
                                  "scheduleSeatId": 100
                                }
                                """))
                .andExpect(status().isConflict())
                .andDo(document("error-conflict", preprocessRequest(prettyPrint()), preprocessResponse(prettyPrint())));
    }

    private void authenticate() {
        MemberPrincipal principal = new MemberPrincipal(1L, "test1", "", List.of());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, ACCESS_TOKEN, principal.getAuthorities())
        );
    }

    private MockHttpServletRequestBuilder apiGet(String path) {
        return get(API_CONTEXT_PATH + path).contextPath(API_CONTEXT_PATH);
    }

    private MockHttpServletRequestBuilder apiPost(String path) {
        return post(API_CONTEXT_PATH + path).contextPath(API_CONTEXT_PATH);
    }

    private MockHttpServletRequestBuilder apiPatch(String path) {
        return patch(API_CONTEXT_PATH + path).contextPath(API_CONTEXT_PATH);
    }

    private MockHttpServletRequestBuilder apiDelete(String path) {
        return delete(API_CONTEXT_PATH + path).contextPath(API_CONTEXT_PATH);
    }

    private MemberResponse memberResponse(MemberStatus status) {
        return new MemberResponse(1L, "test1", "홍길동", "01012345678", status, MemberRole.USER);
    }

    private EventResponse eventResponse() {
        return new EventResponse(1L, 5L, "Spring Concert");
    }

    private EventScheduleResponse scheduleResponse() {
        return new EventScheduleResponse(
                10L,
                1L,
                LocalDateTime.of(2026, 7, 1, 19, 0),
                LocalDateTime.of(2026, 7, 1, 21, 0)
        );
    }

    private ScheduleSeatResponse scheduleSeatResponse() {
        return new ScheduleSeatResponse(
                100L, 10L, 50L, "A", "1", "1", 100, 80,
                VenueSeatType.VIP, 12000L, ScheduleSeatStatus.AVAILABLE
        );
    }

    private ReservationResponse reservationResponse(ReservationStatus status) {
        return new ReservationResponse(
                1000L, 1L, 10L, 100L, status,
                LocalDateTime.of(2026, 7, 1, 18, 5)
        );
    }

    private ReservationSummaryResponse reservationSummaryResponse(ReservationStatus status) {
        return new ReservationSummaryResponse(
                1000L, status, LocalDateTime.of(2026, 7, 1, 18, 5),
                10L, LocalDateTime.of(2026, 7, 1, 19, 0), "Spring Concert",
                100L, "A", "1", "1", VenueSeatType.VIP
        );
    }

    private PaymentSummaryResponse paymentSummaryResponse(PaymentStatus status) {
        return new PaymentSummaryResponse(
                2000L, 1000L, "reservation-1000-order", 10000L, status, PaymentProvider.TOSS,
                LocalDateTime.of(2026, 7, 1, 19, 0), "Spring Concert",
                "A", "1", "1", VenueSeatType.VIP
        );
    }

    private PaymentReadyResponse paymentReadyResponse() {
        return new PaymentReadyResponse(
                2000L, 1000L, "reservation-1000-order", 10000L, PaymentStatus.READY,
                LocalDateTime.of(2026, 7, 11, 10, 5),
                "test-client-key", "Reservation 1000",
                "http://localhost:3001/payments/toss/success",
                "http://localhost:3001/payments/toss/fail"
        );
    }

    private PaymentResponse paymentResponse(PaymentStatus status) {
        return new PaymentResponse(
                2000L, 1000L, "reservation-1000-order", "payment-key",
                10000L, status, PaymentProvider.TOSS
        );
    }

    @TestConfiguration
    static class JwtTestConfig {

        @Bean
        JwtProperties jwtProperties() {
            return new JwtProperties(
                    "event-ticketing-jwt-secret-key-for-test-environment-must-be-long-enough",
                    Duration.ofMinutes(30),
                    Duration.ofDays(30),
                    new JwtProperties.RefreshTokenCookie("refreshToken", "/api/auth", false, "Lax")
            );
        }
    }
}
