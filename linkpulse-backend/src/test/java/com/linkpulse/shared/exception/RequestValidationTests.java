package com.linkpulse.shared.exception;

import com.linkpulse.identity.controller.AuthController;
import com.linkpulse.identity.service.EmailVerificationService;
import com.linkpulse.identity.service.PasswordResetService;
import com.linkpulse.link.controller.LinkController;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.linkpulse.identity.dto.AuthDTOs.AuthResponse;
import com.linkpulse.identity.service.AuthRateLimiter;
import com.linkpulse.identity.service.AuthService;
import com.linkpulse.identity.service.RefreshTokenService;
import com.linkpulse.identity.service.Session;
import com.linkpulse.link.service.LinkService;
import com.linkpulse.shared.config.SecurityConfig;
import com.linkpulse.tenancy.entity.OrgRole;
import com.linkpulse.tenancy.entity.WorkspaceRole;
import com.linkpulse.tenancy.service.MembershipService;
import com.linkpulse.tenancy.service.PolicyService;
import com.linkpulse.tenancy.service.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Invalid request bodies are refused with 400 and an "errors" entry per field, before any service runs. */
@WebMvcTest({AuthController.class, LinkController.class})
@Import({SecurityConfig.class, PolicyService.class})
class RequestValidationTests {

    private static final String URL = "https://example.com";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private AuthRateLimiter rateLimiter;

    @MockitoBean
    private RefreshTokenService refreshTokenService;

    @MockitoBean
    private EmailVerificationService emailVerificationService;

    @MockitoBean
    private PasswordResetService passwordResetService;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private MembershipService membershipService;

    @MockitoBean
    private LinkService linkService;

    @BeforeEach
    void callerIsAMember() {
        when(membershipService.enterWorkspace(any(), any())).thenReturn(new TenantContext(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), WorkspaceRole.MEMBER, OrgRole.MEMBER));
    }

    static Stream<Arguments> invalidFields() {
        return Stream.of(
                arguments("login", "email", null),
                arguments("login", "email", " "),
                arguments("login", "email", "not-an-email"),
                arguments("login", "email", tooLongEmail()),
                arguments("login", "password", null),
                arguments("login", "password", " "),
                arguments("login", "password", "x".repeat(129)),

                arguments("register", "email", null),
                arguments("register", "email", " "),
                arguments("register", "email", "not-an-email"),
                arguments("register", "email", tooLongEmail()),
                arguments("register", "password", null),
                arguments("register", "password", " ".repeat(8)),
                arguments("register", "password", "short12"),
                arguments("register", "password", "x".repeat(129)),
                arguments("register", "name", null),
                arguments("register", "name", " "),
                arguments("register", "name", "x".repeat(256)),
                arguments("register", "organizationName", null),
                arguments("register", "organizationName", " "),
                arguments("register", "organizationName", "x".repeat(256)),

                arguments("createLink", "originalUrl", null),
                arguments("createLink", "originalUrl", " "),
                arguments("createLink", "originalUrl", URL + "/" + "x".repeat(2048)),
                arguments("createLink", "customAlias", "x".repeat(51)),
                arguments("createLink", "title", "x".repeat(256)),

                arguments("updateLink", "originalUrl", " "),
                arguments("updateLink", "originalUrl", URL + "/" + "x".repeat(2048)),
                arguments("updateLink", "title", "x".repeat(256)));
    }

    @ParameterizedTest(name = "[{index}] {0}.{1}")
    @MethodSource("invalidFields")
    void invalidFieldReturns400(String operation, String field, String value) throws Exception {
        Map<String, Object> body = validBody(operation);
        body.put(field, value);

        send(operation, body)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors." + field).isNotEmpty())
                .andExpect(jsonPath("$.errors.length()").value(1));

        verifyNoInteractions(authService, linkService);
    }

    @Test
    void everyInvalidFieldIsReported() throws Exception {
        send("login", Map.of())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").isNotEmpty())
                .andExpect(jsonPath("$.errors.password").isNotEmpty());
    }

    @Test
    void validBodiesAreAccepted() throws Exception {
        Session session = new Session(new AuthResponse(), "token");
        when(authService.login(any(), any())).thenReturn(session);
        when(authService.register(any(), any())).thenReturn(session);

        send("login", validBody("login")).andExpect(status().isOk());
        send("register", validBody("register")).andExpect(status().isCreated());
        send("createLink", validBody("createLink")).andExpect(status().isCreated());
        send("updateLink", validBody("updateLink")).andExpect(status().isOk());
    }

    @Test
    void optionalLinkFieldsMayBeOmitted() throws Exception {
        send("createLink", Map.of("originalUrl", URL)).andExpect(status().isCreated());
        send("updateLink", Map.of("isActive", false)).andExpect(status().isOk());
    }

    private static Map<String, Object> validBody(String operation) {
        return new HashMap<>(switch (operation) {
            case "login" -> Map.of("email", "a@example.com", "password", "pw");
            case "register" -> Map.of("email", "a@example.com", "password", "password1", "name", "A",
                    "organizationName", "Acme");
            case "createLink", "updateLink" -> Map.of("originalUrl", URL, "title", "T");
            default -> throw new IllegalArgumentException(operation);
        });
    }

    private ResultActions send(String operation, Map<String, Object> body) throws Exception {
        HttpMethod method = "updateLink".equals(operation) ? HttpMethod.PUT : HttpMethod.POST;
        String path = switch (operation) {
            case "login", "register" -> "/api/v1/auth/" + operation;
            case "createLink" -> "/api/v1/links";
            case "updateLink" -> "/api/v1/links/" + UUID.randomUUID();
            default -> throw new IllegalArgumentException(operation);
        };
        return mvc.perform(request(method, path)
                .with(jwt().jwt(token -> token.subject(UUID.randomUUID().toString())))
                .header("X-Workspace-Id", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    /** Well-formed, but longer than the 255-character column. */
    private static String tooLongEmail() {
        return "a@" + "example.".repeat(32) + "com";
    }
}
