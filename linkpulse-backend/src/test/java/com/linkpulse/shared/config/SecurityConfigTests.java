package com.linkpulse.shared.config;

import com.linkpulse.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Spring Security is active, but its defaults (login page, logout URL, CSRF, sessions, built-in user) are off. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SecurityConfigTests {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ApplicationContext context;

    @Test
    @WithMockUser
    void requestsGoThroughSpringSecurityWithoutASession() throws Exception {
        var result = mvc.perform(get("/api/organizations"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn();

        assertThat(result.getRequest().getSession(false)).isNull();
    }

    /** The API uses bearer tokens (ADR-002), so writes need no CSRF token: this reaches validation. */
    @Test
    void writesNeedNoCsrfToken() throws Exception {
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").isNotEmpty());
    }

    /** Spring Security's own /login and /logout pages would hide short links with those codes. */
    @ParameterizedTest
    @ValueSource(strings = {"login", "logout"})
    void shortCodesAreNotTakenOverBySecurityPages(String code) throws Exception {
        mvc.perform(get("/{code}", code))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail", containsString("Link not found with code: " + code)));
    }

    @Test
    void browserPreflightRequestsStillWork() throws Exception {
        mvc.perform(options("/api/v1/links").header("Origin", "http://localhost:3000")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(header().exists("Access-Control-Allow-Origin"));
    }

    /** Otherwise Spring Boot creates a user named "user" and logs its password at startup. */
    @Test
    void thereIsNoBuiltInUser() {
        assertThat(context.getBeansOfType(UserDetailsService.class)).isEmpty();
    }
}
