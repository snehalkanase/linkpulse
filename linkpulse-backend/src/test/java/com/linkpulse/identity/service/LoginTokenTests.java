package com.linkpulse.identity.service;

import com.jayway.jsonpath.JsonPath;
import com.linkpulse.TestcontainersConfiguration;
import com.nimbusds.jose.jwk.RSAKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSender;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Register and login used to return "mock-jwt-token-" plus the user id. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LoginTokenTests {

    /** Signing up sends an email. */
    @MockitoBean
    private MailSender mailSender;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private RSAKey signingKey;

    private final String email = UUID.randomUUID() + "@example.com";
    private UUID orgId;
    private String registered;
    private UUID userId;

    @BeforeEach
    void register() throws Exception {
        registered = send("register", """
                {"email":"%s","password":"password1","name":"T","organizationName":"Acme"}"""
                .formatted(email))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        userId = UUID.fromString(JsonPath.read(registered, "$.userId"));
        orgId = UUID.fromString(JsonPath.read(registered, "$.organizationId"));
    }

    @Test
    void registerReturnsATokenForTheNewUser() throws Exception {
        assertTokenIsFor(tokenIn(registered), "OWNER");
    }

    @Test
    void loginReturnsATokenWithTheRoleFromTheMembership() throws Exception {
        jdbc.update("UPDATE org_members SET role = 'MEMBER' WHERE user_id = ?", userId);

        assertTokenIsFor(tokenIn(login()), "MEMBER");
    }

    /** Logging out on one device must not end the session on another. */
    @Test
    void everyLoginIsItsOwnSession() throws Exception {
        assertThat(tokenIn(login()).getClaimAsString("sid"))
                .isNotBlank().isNotEqualTo(tokenIn(login()).getClaimAsString("sid"));
    }

    @Test
    void someoneWhoIsNoLongerAMemberGetsNoToken() throws Exception {
        jdbc.update("DELETE FROM org_members WHERE user_id = ?", userId);

        send("login", credentials())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.token").doesNotExist());
    }

    private void assertTokenIsFor(Jwt token, String role) {
        assertThat(token.getSubject()).isEqualTo(userId.toString());
        assertThat(token.getClaimAsString("org")).isEqualTo(orgId.toString());
        assertThat(token.getClaimAsStringList("roles")).containsExactly(role);
    }

    /** Checks the signature with the public key of the running app. */
    private Jwt tokenIn(String response) throws Exception {
        return NimbusJwtDecoder.withPublicKey(signingKey.toRSAPublicKey()).build()
                .decode(JsonPath.read(response, "$.token"));
    }

    private String login() throws Exception {
        return send("login", credentials())
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private String credentials() {
        return "{\"email\":\"" + email + "\",\"password\":\"password1\"}";
    }

    private ResultActions send(String action, String body) throws Exception {
        return mvc.perform(post("/api/v1/auth/" + action).contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
