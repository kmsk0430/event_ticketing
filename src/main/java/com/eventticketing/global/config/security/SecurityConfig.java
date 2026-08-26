package com.eventticketing.global.config.security;

import com.eventticketing.global.config.security.jwt.JwtAuthenticationFilter;
import com.eventticketing.global.config.security.jwt.JwtProperties;
import com.eventticketing.core.member.AdminPermission;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtAuthenticationFilter jwtAuthenticationFilter,
            AuthenticationEntryPoint authenticationEntryPoint,
            RestAccessDeniedHandler accessDeniedHandler
    ) throws Exception {
        http
                .cors(Customizer.withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler)
                )
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/ping").permitAll()
                        .requestMatchers(HttpMethod.POST, "/members").permitAll()
                        .requestMatchers(HttpMethod.POST, "/auth/login").permitAll()
                        .requestMatchers(HttpMethod.POST, "/auth/reissue").permitAll()
                        .requestMatchers(HttpMethod.GET, "/events/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/event-schedules/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/info", "/actuator/prometheus").permitAll()
                        .requestMatchers(HttpMethod.POST, "/admin/members").hasAuthority(AdminPermission.ADMIN_ACCOUNT_CREATE.name())
                        .requestMatchers(HttpMethod.PATCH, "/admin/members/*/permissions").hasAuthority(AdminPermission.ADMIN_ACCOUNT_UPDATE.name())
                        .requestMatchers(HttpMethod.GET, "/admin/members", "/admin/members/**")
                        .hasAuthority(AdminPermission.ADMIN_ACCOUNT_VIEW.name())
                        // 수동 실행 계열(resume-cancel, 향후 수동 개입 API 포함)을 개별 나열하지 않고
                        // 경로 전체에 EXECUTE를 걸어 새 POST 추가 시 matcher 누락이 생기지 않게 한다.
                        .requestMatchers(HttpMethod.POST, "/admin/payments/recovery/**")
                        .hasAuthority(AdminPermission.PAYMENT_RECOVERY_EXECUTE.name())
                        .requestMatchers(HttpMethod.GET, "/admin/payments/recovery/**")
                        .hasAuthority(AdminPermission.PAYMENT_RECOVERY_VIEW.name())
                        .requestMatchers(HttpMethod.GET, "/admin/payment-ledger-entries")
                        .hasAuthority(AdminPermission.PAYMENT_LEDGER_VIEW.name())
                        .requestMatchers(HttpMethod.GET, "/admin/payments/*/reconciliation")
                        .hasAuthority(AdminPermission.PAYMENT_RECONCILIATION_VIEW.name())
                        .requestMatchers(HttpMethod.GET, "/admin/sales-summary")
                        .hasAuthority(AdminPermission.SALES_VIEW.name())
                        .requestMatchers(HttpMethod.POST, "/admin/venues").hasAuthority(AdminPermission.VENUE_MANAGE.name())
                        .requestMatchers(HttpMethod.PATCH, "/admin/venues/*", "/admin/venues/*/deactivate")
                        .hasAuthority(AdminPermission.VENUE_MANAGE.name())
                        .requestMatchers(HttpMethod.POST, "/admin/venues/*/seats", "/admin/venues/*/seats/bulk")
                        .hasAuthority(AdminPermission.SEAT_MANAGE.name())
                        .requestMatchers(HttpMethod.PATCH, "/admin/venues/*/seats/**")
                        .hasAuthority(AdminPermission.SEAT_MANAGE.name())
                        .requestMatchers(HttpMethod.POST, "/admin/schedule-seats").hasAuthority(AdminPermission.SEAT_MANAGE.name())
                        .requestMatchers(HttpMethod.PATCH,
                                "/admin/schedule-seats/*/price",
                                "/admin/event-schedules/*/sections/*/price")
                        .hasAuthority(AdminPermission.SEAT_MANAGE.name())
                        .requestMatchers(HttpMethod.POST, "/admin/events").hasAuthority(AdminPermission.EVENT_MANAGE.name())
                        .requestMatchers(HttpMethod.PATCH, "/admin/events/**").hasAuthority(AdminPermission.EVENT_MANAGE.name())
                        .requestMatchers(HttpMethod.POST, "/admin/event-schedules").hasAuthority(AdminPermission.SCHEDULE_MANAGE.name())
                        .requestMatchers(HttpMethod.PATCH, "/admin/event-schedules/**").hasAuthority(AdminPermission.SCHEDULE_MANAGE.name())
                        // 위 세부 권한 matcher에 걸리지 않은 나머지 /admin/** 경로의 기본 규칙.
                        // (matcher는 첫 매칭만 적용된다) GET /admin/venues/*/seats처럼
                        // 세부 권한이 없는 운영 조회는 관리자 역할만 요구한다.
                        .requestMatchers("/admin/**").hasAnyRole("ADMIN", "SUPER_ADMIN")
                        .anyRequest().authenticated()
                )
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${app.cors.allowed-origins}") List<String> allowedOrigins
    ) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(allowedOrigins);
        configuration.setAllowedMethods(List.of("GET", "POST", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept"));
        configuration.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
