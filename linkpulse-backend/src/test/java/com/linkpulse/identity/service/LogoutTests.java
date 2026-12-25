package com.linkpulse.identity.service;

import com.linkpulse.TestcontainersConfiguration;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.service.OrganizationService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** POST /api/v1/auth/logout ends the session and clears the refresh cookie (ADR-002). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LogoutTests {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private OrganizationService organizationService;

    private final String email = UUID.randomUUID() + "@example.com";
    private String token;

    @BeforeEach
    void register() throws Exception {
        Organization org = new Organization();
        org.setName("Logout");
        org.setCode("LO" + UUID.randomUUID().toString().substring(0, 8));
        organizationService.createOrganization(org);
        token = tokenIn(send(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"%s","password":"password1","name":"L","organizationCode":"%s"}"""
                .formatted(email, org.getCode()))));
    }

    @Test
    void refreshNoLongerWorksAfterLogout() throws Exception {
        expectLoggedOut(auth("logout", token));

        assertThat(auth("refresh", token).getStatus()).isEqualTo(401);
    }

    /** For example when a refresh in another tab replaced the cookie just before. */
    @Test
    void loggingOutWithAReplacedTokenEndsTheSessionToo() throws Exception {
        String current = tokenIn(auth("refresh", token));

        expectLoggedOut(auth("logout", token));

        assertThat(auth("refresh", current).getStatus()).isEqualTo(401);
    }

    @Test
    void otherSessionsStayLoggedIn() throws Exception {
        String otherDevice = tokenIn(send(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"password1\"}")));

        expectLoggedOut(auth("logout", token));

        assertThat(auth("refresh", otherDevice).getStatus()).isEqualTo(200);
    }

    /** The user wants to be logged out, and they are, so there is nothing to complain about. */
    @Test
    void loggingOutWithoutASessionSucceeds() throws Exception {
        auth("logout", token);

        expectLoggedOut(auth("logout", token));
        expectLoggedOut(auth("logout", "made-up"));
        expectLoggedOut(send(post("/api/v1/auth/logout")));
    }

    private static void expectLoggedOut(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).isEqualTo(204);
        assertThat(response.getContentAsString()).isEmpty();

        Cookie cookie = response.getCookie("refresh_token");
        assertThat(cookie).isNotNull();
        assertThat(cookie.getValue()).isEmpty();
        assertThat(cookie.getMaxAge()).isZero();
        // A browser only removes the cookie if the path is the same as when it was set.
        assertThat(cookie.getPath()).isEqualTo("/api/v1/auth");
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getSecure()).isTrue();
    }

    private static String tokenIn(MockHttpServletResponse response) {
        assertThat(response.getCookie("refresh_token")).isNotNull();
        return response.getCookie("refresh_token").getValue();
    }

    private MockHttpServletResponse auth(String action, String refreshToken) throws Exception {
        return send(post("/api/v1/auth/" + action).cookie(new Cookie("refresh_token", refreshToken)));
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse();
    }
}
