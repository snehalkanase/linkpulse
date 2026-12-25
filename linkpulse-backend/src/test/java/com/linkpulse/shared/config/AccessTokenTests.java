package com.linkpulse.shared.config;

import com.linkpulse.identity.service.TokenService;
import com.linkpulse.tenancy.entity.OrgRole;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What happens to a request with a good, a bad or no access token. Uses the real security rules, no database. */
@WebMvcTest(AccessTokenTests.Probe.class)
@Import({AccessTokenTests.Probe.class, SecurityConfig.class, JwtKeyConfig.class, TokenService.class})
@EnableConfigurationProperties(AppProperties.class)
class AccessTokenTests {

    private static final UUID USER = UUID.randomUUID();

    /** Endpoints that show who Spring Security thinks is calling. */
    @RestController
    static class Probe {

        @GetMapping({"/api/test/whoami", "/api/v1/auth/test"})
        String whoami() {
            Authentication caller = SecurityContextHolder.getContext().getAuthentication();
            return caller.getName() + " " + caller.getAuthorities();
        }

        @GetMapping("/api/test/forbidden")
        String forbidden() {
            throw new AccessDeniedException("internal reason");
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TokenService tokens;

    @Autowired
    private RSAKey signingKey;

    @Test
    void validTokenIdentifiesTheUserAndTheirOrganizationRole() throws Exception {
        call("/api/test/whoami", validToken())
                .andExpect(status().isOk())
                .andExpect(content().string(USER + " [ROLE_ORG_OWNER]"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"garbage", "expired", "changed role", "signed with another key", "not signed"})
    void badTokenIsRefusedWith401(String kind) throws Exception {
        expectProblem(call("/api/test/whoami", badToken(kind)), 401)
                .andExpect(header().string("WWW-Authenticate", startsWith("Bearer")))
                .andExpect(jsonPath("$.detail").value("The access token is invalid or has expired."))
                .andExpect(jsonPath("$.instance").value("/api/test/whoami"));
    }

    /** The access rules come later (D08.1 in the plan); until then no token is fine. */
    @Test
    void requestsWithoutATokenAreStillAllowed() throws Exception {
        mvc.perform(get("/api/test/whoami")).andExpect(status().isOk());
    }

    /** A client whose token just expired may still send it when it logs in again or refreshes. */
    @Test
    void authEndpointsIgnoreABadToken() throws Exception {
        call("/api/v1/auth/test", badToken("expired")).andExpect(status().isOk());
    }

    @Test
    void refusedActionIs403ForSomeoneLoggedIn() throws Exception {
        expectProblem(call("/api/test/forbidden", validToken()), 403)
                .andExpect(jsonPath("$.detail").value("You don't have permission to do this."));
    }

    /** Not 403: logging in could help. */
    @Test
    void refusedActionIs401ForSomeoneNotLoggedIn() throws Exception {
        expectProblem(mvc.perform(get("/api/test/forbidden")), 401)
                .andExpect(header().string("WWW-Authenticate", startsWith("Bearer")))
                .andExpect(jsonPath("$.detail").value("You need to log in to do this."));
    }

    private String validToken() {
        return tokens.issueAccessToken(USER, UUID.randomUUID(), UUID.randomUUID(), OrgRole.OWNER);
    }

    private String badToken(String kind) throws Exception {
        Instant now = Instant.now();
        return switch (kind) {
            case "garbage" -> "not-a-token";
            // Older than the 60 seconds of clock difference that Spring Security tolerates.
            case "expired" -> sign(signingKey, now.minusSeconds(120));
            case "signed with another key" -> sign(new RSAKeyGenerator(2048).generate(), now.plusSeconds(60));
            case "not signed" -> new PlainJWT(claims(now.plusSeconds(60))).serialize();
            case "changed role" -> {
                String[] parts = tokens.issueAccessToken(
                        USER, UUID.randomUUID(), UUID.randomUUID(), OrgRole.MEMBER).split("\\.");
                String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)
                        .replace("MEMBER", "OWNER");
                yield parts[0] + "." + Base64.getUrlEncoder().withoutPadding()
                        .encodeToString(payload.getBytes(StandardCharsets.UTF_8)) + "." + parts[2];
            }
            default -> throw new IllegalArgumentException(kind);
        };
    }

    private static String sign(RSAKey key, Instant expiresAt) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims(expiresAt));
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private static JWTClaimsSet claims(Instant expiresAt) {
        return new JWTClaimsSet.Builder().subject(USER.toString()).claim("roles", new String[]{"OWNER"})
                .issueTime(Date.from(expiresAt.minusSeconds(900))).expirationTime(Date.from(expiresAt)).build();
    }

    private ResultActions call(String path, String token) throws Exception {
        MockHttpServletRequestBuilder request = get(path).header("Authorization", "Bearer " + token);
        return mvc.perform(request);
    }

    private static ResultActions expectProblem(ResultActions result, int status) throws Exception {
        return result
                .andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status));
    }
}
