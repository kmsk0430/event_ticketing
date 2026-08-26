package com.eventticketing.global.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ProdConfigurationTest {

    private final PropertySource<?> properties = loadProdProperties();

    @DisplayName("운영 프로필은 DB 스키마를 변경하지 않고 검증만 한다")
    @Test
    void jpaSchemaPolicy_isValidateOnly() {
        assertThat(properties.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
        assertThat(properties.getProperty("spring.jpa.open-in-view")).isEqualTo(false);
        assertThat(properties.getProperty("spring.jpa.show-sql")).isEqualTo(false);
    }

    @DisplayName("운영 비밀값과 외부 주소는 환경변수 주입을 강제한다")
    @Test
    void secretsAndExternalEndpoints_requireEnvironmentVariables() {
        assertThat(properties.getProperty("spring.datasource.password")).isEqualTo("${DB_PASSWORD}");
        assertThat(properties.getProperty("spring.data.redis.password")).isEqualTo("${REDIS_PASSWORD}");
        assertThat(properties.getProperty("jwt.secret")).isEqualTo("${JWT_SECRET}");
        assertThat(properties.getProperty("payment.toss.secret-key")).isEqualTo("${TOSS_SECRET_KEY}");
        assertThat(properties.getProperty("app.cors.allowed-origins")).isEqualTo("${CORS_ALLOWED_ORIGINS}");
    }

    @DisplayName("운영 쿠키와 관리 엔드포인트는 안전한 기본값을 사용한다")
    @Test
    void cookieAndManagementEndpoints_useSafeDefaults() {
        assertThat(properties.getProperty("jwt.refresh-token-cookie.secure")).isEqualTo(true);
        assertThat(properties.getProperty("management.server.address"))
                .isEqualTo("${MANAGEMENT_ADDRESS:127.0.0.1}");
        assertThat(properties.getProperty("management.endpoint.health.show-details")).isEqualTo("never");
        assertThat(properties.getProperty("management.endpoints.web.exposure.include"))
                .isEqualTo("health,info,prometheus");
    }

    private static PropertySource<?> loadProdProperties() {
        try {
            List<PropertySource<?>> sources = new YamlPropertySourceLoader()
                    .load("prod", new ClassPathResource("application-prod.yaml"));
            return sources.get(0);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not load production configuration.", exception);
        }
    }
}
