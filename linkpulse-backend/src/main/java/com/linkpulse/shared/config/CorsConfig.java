package com.linkpulse.shared.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.time.Duration;
import java.util.List;

/**
 * Which websites may call the API from a browser: only our own web app (ADR-002). Scripts and
 * servers aren't affected, and short links work from everywhere.
 */
@Configuration
public class CorsConfig {

    /** Spring Security finds this bean by its name. */
    @Bean
    public CorsConfigurationSource corsConfigurationSource(AppProperties properties) {
        CorsConfiguration webApp = new CorsConfiguration();
        webApp.setAllowedOrigins(List.of(properties.webOrigin()));
        webApp.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
        webApp.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE, "X-Workspace-Id"));
        webApp.setExposedHeaders(List.of(HttpHeaders.RETRY_AFTER)); // how long to wait after a 429
        webApp.setAllowCredentials(true); // the refresh cookie
        webApp.setMaxAge(Duration.ofHours(1)); // how long browsers remember this answer

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", webApp);
        return source;
    }
}
