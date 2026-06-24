package com.eventticketing.global.config.docs;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Path;

@Configuration
@Profile("local")
public class LocalRestDocsConfig implements WebMvcConfigurer {

    @Bean
    @Order(0)
    SecurityFilterChain restDocsSecurityFilterChain(HttpSecurity http) throws Exception {
        return http
                .securityMatcher("/docs/**")
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .build();
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String docsLocation = Path.of("build", "docs", "asciidoc")
                .toAbsolutePath()
                .toUri()
                .toString();
        if (!docsLocation.endsWith("/")) {
            docsLocation += "/";
        }

        registry.addResourceHandler("/docs/**")
                .addResourceLocations(docsLocation);
    }
}
