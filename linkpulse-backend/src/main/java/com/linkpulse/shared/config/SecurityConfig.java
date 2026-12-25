package com.linkpulse.shared.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Who is calling: a request with an access token is checked and identified (ADR-002); a bad
 * token gets a 401.
 *
 * <p>TEMPORARY: requests without a token are still allowed everywhere.
 */
@Configuration
public class SecurityConfig {

    private static final String AUTH_ENDPOINTS = "/api/v1/auth/";

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectMapper json) throws Exception {
        SecurityErrorHandler errors = new SecurityErrorHandler(json);
        return http
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                .oauth2ResourceServer(server -> server
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(authoritiesFromRoles()))
                        .bearerTokenResolver(bearerTokenResolver())
                        .authenticationEntryPoint(errors)
                        .accessDeniedHandler(errors))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(errors)
                        .accessDeniedHandler(errors))
                // Requests carry a bearer token, which browsers don't send by themselves,
                // so there is no session to keep and no CSRF to protect against.
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable)
                // On by default, and it would answer /logout instead of the short link with that code.
                .logout(AbstractHttpConfigurer::disable)
                .build();
    }

    /** "roles": ["OWNER"] becomes ROLE_ORG_OWNER; ORG because workspaces have an ADMIN and MEMBER role too. */
    private static JwtAuthenticationConverter authoritiesFromRoles() {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix("ROLE_ORG_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return converter;
    }

    /**
     * Ignores the token on the auth endpoints: a client whose token has expired must be able to
     * log in or refresh, even if it still sends the old one.
     */
    private static BearerTokenResolver bearerTokenResolver() {
        BearerTokenResolver standard = new DefaultBearerTokenResolver();
        return request -> request.getRequestURI().startsWith(AUTH_ENDPOINTS) ? null : standard.resolve(request);
    }
}
