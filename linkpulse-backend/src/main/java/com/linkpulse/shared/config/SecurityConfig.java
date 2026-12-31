package com.linkpulse.shared.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Who may call what (ADR-002): everything needs a valid access token, except the public endpoints
 * below. This only checks that the caller is logged in, not whose data they ask for.
 */
@Configuration
@EnableMethodSecurity // for the @PreAuthorize role rules, see PolicyService
public class SecurityConfig {

    private static final String AUTH_ENDPOINTS = "/api/v1/auth/";
    private static final String SHORT_LINK = "/{code}";
    private static final String[] API_DOCS = {"/v3/api-docs", "/v3/api-docs.yaml", "/v3/api-docs/**", "/swagger-ui/**"};

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http, ObjectMapper json,
            @Value("${springdoc.api-docs.enabled:false}") boolean apiDocsEnabled) throws Exception {
        SecurityErrorHandler errors = new SecurityErrorHandler(json);
        return http
                .authorizeHttpRequests(requests -> {
                    // The server's own error page, or a 400 it reports would turn into a 401.
                    requests.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll();
                    requests.requestMatchers(HttpMethod.GET, SHORT_LINK).permitAll();
                    requests.requestMatchers(HttpMethod.HEAD, SHORT_LINK).permitAll();
                    requests.requestMatchers(AUTH_ENDPOINTS + "**").permitAll();
                    // The invited person may not have an account yet. The token in the path is their proof.
                    requests.requestMatchers(HttpMethod.POST, "/api/v1/invitations/*/accept").permitAll();
                    requests.requestMatchers("/actuator/health").permitAll();
                    if (apiDocsEnabled) {
                        requests.requestMatchers(API_DOCS).permitAll();
                    }
                    requests.anyRequest().authenticated();
                })
                // See CorsConfig. Checked first, because browsers' preflight requests never carry a token.
                .cors(Customizer.withDefaults())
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
