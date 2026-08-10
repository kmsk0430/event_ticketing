package com.eventticketing.controller;

import com.eventticketing.domain.reservation.ReservationConcurrencyExperimentService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class ReservationExperimentControllerProfileTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(TestConfig.class);

    @DisplayName("local 프로필에서는 좌석 선점 비교 컨트롤러를 등록한다")
    @Test
    void localProfile_registersExperimentController() {
        contextRunner
                .withPropertyValues("spring.profiles.active=local")
                .run(context -> assertThat(context).hasSingleBean(ReservationExperimentController.class));
    }

    @DisplayName("운영 프로필에서는 좌석 선점 비교 컨트롤러를 등록하지 않는다")
    @Test
    void productionProfile_doesNotRegisterExperimentController() {
        contextRunner
                .withPropertyValues("spring.profiles.active=prod")
                .run(context -> assertThat(context).doesNotHaveBean(ReservationExperimentController.class));
    }

    @Configuration(proxyBeanMethods = false)
    @Import(ReservationExperimentController.class)
    static class TestConfig {

        @Bean
        ReservationConcurrencyExperimentService reservationConcurrencyExperimentService() {
            return mock(ReservationConcurrencyExperimentService.class);
        }
    }
}
