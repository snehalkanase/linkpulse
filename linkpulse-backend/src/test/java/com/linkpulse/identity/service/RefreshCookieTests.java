package com.linkpulse.identity.service;

import com.jayway.jsonpath.JsonPath;
import com.linkpulse.TestcontainersConfiguration;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.service.OrganizationService;
import com.nimbusds.jwt.SignedJWT;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** The refresh token that login and sign-up put in a cookie (ADR-002). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RefreshCookieTests {

    private static final Duration THIRTY_DAYS = Duration.ofDays(30);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private JdbcTemplate jdbc;

    private final String email = UUID.randomUUID() + "@example.com";
    private MockHttpServletResponse registered;

    @BeforeEach
    void register() throws Exception {
        Organization org = new Organization();
        org.setName("Cookies");
        org.setCode("CK" + UUID.randomUUID().toString().substring(0, 8));
        organizationService.createOrganization(org);
        registered = send("register", """
                {"email":"%s","password":"password1","name":"C","organizationCode":"%s"}"""
                .formatted(email, org.getCode()));
        assertThat(registered.getStatus()).isEqualTo(201);
    }

    /** Page scripts can't read it, and the browser sends it only to our own auth endpoints. */
    @Test
    void loginAndRegisterSetALockedDownCookie() throws Exception {
        for (MockHttpServletResponse response : List.of(registered, login("password1"))) {
            Cookie cookie = refreshCookie(response);

            assertThat(cookie.isHttpOnly()).isTrue();
            assertThat(cookie.getSecure()).isTrue();
            assertThat(cookie.getAttribute("SameSite")).isEqualTo("Strict");
            assertThat(cookie.getPath()).isEqualTo("/api/v1/auth");
            assertThat(cookie.getDomain()).isNull();
            assertThat(cookie.getMaxAge()).isEqualTo((int) THIRTY_DAYS.toSeconds());
        }
    }

    @Test
    void theDatabaseHoldsOnlyTheHash() throws Exception {
        MockHttpServletResponse response = login("password1");
        String token = refreshCookie(response).getValue();

        Map<String, Object> row = storedFor(token);

        assertThat(row.toString()).doesNotContain(token);
        assertThat(row).containsEntry("user_agent", "Firefox").containsEntry("revoked_at", null);
        assertThat(row.get("user_id")).hasToString(JsonPath.read(response.getContentAsString(), "$.userId"));
        Instant expiresAt = ((java.sql.Timestamp) row.get("expires_at")).toInstant();
        assertThat(expiresAt).isCloseTo(Instant.now().plus(THIRTY_DAYS), within(1, ChronoUnit.MINUTES));
    }

    /** Logout finds the session to end through this link. */
    @Test
    void theAccessTokenNamesTheRefreshTokenFamily() throws Exception {
        MockHttpServletResponse response = login("password1");

        String accessToken = JsonPath.read(response.getContentAsString(), "$.token");
        assertThat(storedFor(refreshCookie(response).getValue()).get("family_id"))
                .hasToString(SignedJWT.parse(accessToken).getJWTClaimsSet().getStringClaim("sid"));
    }

    @Test
    void everyLoginGetsItsOwn256BitToken() throws Exception {
        String first = refreshCookie(login("password1")).getValue();
        String second = refreshCookie(login("password1")).getValue();

        assertThat(first).isNotEqualTo(second);
        assertThat(Base64.getUrlDecoder().decode(first)).hasSize(32);
    }

    /** In the body, page scripts could read it, which is what the cookie prevents. */
    @Test
    void theTokenIsNotInTheResponseBody() throws Exception {
        MockHttpServletResponse response = login("password1");

        assertThat(response.getContentAsString()).doesNotContain(refreshCookie(response).getValue());
    }

    @Test
    void aFailedLoginSetsNoCookie() throws Exception {
        MockHttpServletResponse response = login("wrong-password");

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getCookies()).isEmpty();
    }

    private static Cookie refreshCookie(MockHttpServletResponse response) {
        Cookie cookie = response.getCookie("refresh_token");
        assertThat(cookie).as("refresh_token cookie").isNotNull();
        return cookie;
    }

    private Map<String, Object> storedFor(String token) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        return jdbc.queryForMap("SELECT * FROM refresh_tokens WHERE token_hash = ?", HexFormat.of().formatHex(hash));
    }

    private MockHttpServletResponse login(String password) throws Exception {
        return send("login", "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
    }

    private MockHttpServletResponse send(String action, String body) throws Exception {
        return mvc.perform(post("/api/v1/auth/" + action).header("User-Agent", "Firefox")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
    }
}
