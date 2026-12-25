package com.linkpulse.identity.service;

import com.jayway.jsonpath.JsonPath;
import com.linkpulse.TestcontainersConfiguration;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.service.OrganizationService;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** POST /api/v1/auth/refresh: every use replaces the token, and using an old one ends the session (ADR-002). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RefreshTests {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private JdbcTemplate jdbc;

    private final String email = UUID.randomUUID() + "@example.com";
    private MockHttpServletResponse registered;
    private UUID userId;

    @BeforeEach
    void register() throws Exception {
        Organization org = new Organization();
        org.setName("Refresh");
        org.setCode("RF" + UUID.randomUUID().toString().substring(0, 8));
        organizationService.createOrganization(org);
        registered = send(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"%s","password":"password1","name":"R","organizationCode":"%s"}"""
                .formatted(email, org.getCode())));
        assertThat(registered.getStatus()).isEqualTo(201);
        userId = UUID.fromString(JsonPath.read(registered.getContentAsString(), "$.userId"));
    }

    @Test
    void refreshReturnsNewTokensForTheSameSession() throws Exception {
        String old = tokenIn(registered);

        MockHttpServletResponse response = refresh(old);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(tokenIn(response)).isNotEqualTo(old);
        assertThat(response.getCookie("refresh_token").isHttpOnly()).isTrue();
        assertThat(claimsIn(response).getSubject()).isEqualTo(userId.toString());
        assertThat(claimsIn(response).getStringClaim("sid")).isEqualTo(claimsIn(registered).getStringClaim("sid"));
        assertThat(refresh(tokenIn(response)).getStatus()).as("the new token works").isEqualTo(200);
    }

    @Test
    void theOldTokenIsMarkedAsReplacedByTheNewOne() throws Exception {
        refresh(tokenIn(registered));

        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM refresh_tokens old JOIN refresh_tokens new ON old.replaced_by = new.id
                WHERE old.user_id = ? AND old.revoked_at IS NOT NULL AND new.revoked_at IS NULL
                  AND old.family_id = new.family_id""", Integer.class, userId)).isEqualTo(1);
    }

    /** One of the two holders is a thief, and there is no telling which, so both must log in again. */
    @Test
    void reusingAReplacedTokenEndsTheSession() throws Exception {
        String stolen = tokenIn(registered);
        String current = tokenIn(refresh(stolen));

        expectRefused(refresh(stolen));

        expectRefused(refresh(current));
    }

    @Test
    void reuseLeavesTheUsersOtherSessionsAlone() throws Exception {
        String otherDevice = tokenIn(login());
        String stolen = tokenIn(registered);
        refresh(stolen);
        refresh(stolen);

        assertThat(refresh(otherDevice).getStatus()).isEqualTo(200);
    }

    /** Whichever request comes second is a reuse, so even the token the first one got must be dead. */
    @RepeatedTest(5)
    void simultaneousUseOfOneTokenEndsTheSession() throws Exception {
        String token = tokenIn(registered);
        CyclicBarrier start = new CyclicBarrier(2);
        Callable<Integer> request = () -> {
            start.await();
            return refresh(token).getStatus();
        };
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> results = List.of(threads.submit(request), threads.submit(request));
            assertThat(List.of(results.get(0).get(), results.get(1).get())).containsExactlyInAnyOrder(200, 401);
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE user_id = ? AND revoked_at IS NULL",
                Integer.class, userId)).isZero();
    }

    @Test
    void anExpiredTokenIsRefused() throws Exception {
        jdbc.update("UPDATE refresh_tokens SET expires_at = now() - interval '1 second' WHERE user_id = ?", userId);

        expectRefused(refresh(tokenIn(registered)));
    }

    @Test
    void anUnknownOrMissingTokenIsRefused() throws Exception {
        expectRefused(refresh("made-up"));
        expectRefused(refresh(""));
        expectRefused(send(post("/api/v1/auth/refresh")));
    }

    /** The role may have changed since the last token, so it is read again. */
    @Test
    void theNewAccessTokenHasTheCurrentRole() throws Exception {
        jdbc.update("UPDATE org_members SET role = 'ADMIN' WHERE user_id = ?", userId);

        assertThat(claimsIn(refresh(tokenIn(registered))).getStringListClaim("roles")).containsExactly("ADMIN");
    }

    @Test
    void someoneWhoIsNoLongerAMemberCannotRefresh() throws Exception {
        jdbc.update("DELETE FROM org_members WHERE user_id = ?", userId);

        MockHttpServletResponse response = refresh(tokenIn(registered));

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getCookies()).isEmpty();
    }

    private static void expectRefused(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(response.getContentAsString()).contains("Your session has ended. Please log in again.");
        assertThat(response.getCookies()).isEmpty();
    }

    private static String tokenIn(MockHttpServletResponse response) {
        Cookie cookie = response.getCookie("refresh_token");
        assertThat(cookie).as("refresh_token cookie, status " + response.getStatus()).isNotNull();
        return cookie.getValue();
    }

    private static JWTClaimsSet claimsIn(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).isLessThan(300);
        String accessToken = JsonPath.read(response.getContentAsString(), "$.token");
        return SignedJWT.parse(accessToken).getJWTClaimsSet();
    }

    private MockHttpServletResponse refresh(String token) throws Exception {
        return send(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", token)));
    }

    private MockHttpServletResponse login() throws Exception {
        return send(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"password1\"}"));
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse();
    }
}
