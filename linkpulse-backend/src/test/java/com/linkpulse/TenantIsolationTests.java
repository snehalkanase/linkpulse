package com.linkpulse;

import com.jayway.jsonpath.JsonPath;
import com.linkpulse.link.dto.CreateLinkRequest;
import com.linkpulse.link.dto.UpdateLinkRequest;
import com.linkpulse.tenancy.dto.ChangeRoleRequest;
import com.linkpulse.tenancy.dto.CreateWorkspaceRequest;
import com.linkpulse.tenancy.dto.InviteRequest;
import com.linkpulse.tenancy.dto.RenameOrganizationRequest;
import com.linkpulse.tenancy.dto.UpdateWorkspaceRequest;
import com.linkpulse.tenancy.entity.WorkspaceRole;
import com.linkpulse.tenancy.service.OrgContext;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSender;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;

import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Calls every endpoint the app has as the owner of another organization, so that a new endpoint
 * is checked without anyone thinking of it (BUG-09).
 *
 * <p>If this fails for an endpoint you just added, give it a TenantContext parameter and look its
 * data up by workspace (or an OrgContext, if it is about the organization itself). Only an endpoint that has no workspace data belongs in NO_WORKSPACE_DATA.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TenantIsolationTests {

    private static final Map<String, String> NO_WORKSPACE_DATA = Map.ofEntries(
            entry("GET /{shortCode}", "public: short links work for everyone"),
            entry("POST /api/v1/auth/register", "public"),
            entry("POST /api/v1/auth/login", "public"),
            entry("POST /api/v1/auth/refresh", "public"),
            entry("POST /api/v1/auth/logout", "public"),
            entry("POST /api/v1/auth/verify-email", "the token decides, see EmailVerificationTests"),
            entry("POST /api/v1/auth/password-reset", "public"),
            entry("POST /api/v1/auth/password-reset/confirm", "the token decides, see PasswordResetTests"),
            entry("GET /api/v1/me", "only about the caller, see MeTests"),
            entry("PATCH /api/v1/me", "only about the caller, see MeTests"),
            entry("POST /api/v1/me/password", "only about the caller, see PasswordChangeTests"),
            entry("POST /api/v1/me/verification-email", "only about the caller, see EmailVerificationTests"),
            entry("POST /api/v1/invitations/{token}/accept", "the token decides, see InvitationTests"));

    /** A valid body for each request type. */
    private static final Map<Class<?>, String> BODIES = Map.of(
            CreateLinkRequest.class, "{\"originalUrl\":\"https://example.com\"}",
            UpdateLinkRequest.class, "{\"title\":\"Changed\"}",
            RenameOrganizationRequest.class, "{\"name\":\"Changed\"}",
            CreateWorkspaceRequest.class, "{\"name\":\"New\",\"slug\":\"new\"}",
            UpdateWorkspaceRequest.class, "{\"name\":\"Changed\"}",
            InviteRequest.class, "{\"email\":\"invited@example.com\",\"role\":\"VIEWER\"}",
            ChangeRoleRequest.class, "{\"role\":\"VIEWER\"}");

    /** Inviting someone sends an email. */
    @MockitoBean
    private MailSender mailSender;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ApplicationContext app;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    @TestFactory
    Stream<DynamicTest> strangersCannotReachTheWorkspaceThrough() {
        Map<String, HandlerMethod> tested = endpoints();
        tested.keySet().removeAll(NO_WORKSPACE_DATA.keySet());
        assertThat(tested).isNotEmpty();
        return tested.entrySet().stream().map(endpoint -> DynamicTest.dynamicTest(endpoint.getKey(),
                () -> attack(endpoint.getKey(), endpoint.getValue())));
    }

    /** So that an exception doesn't outlive its endpoint and hide a new one with the same path. */
    @Test
    void everyExceptionStillExists() {
        assertThat(endpoints()).containsKeys(NO_WORKSPACE_DATA.keySet().toArray(String[]::new));
    }

    private void attack(String endpoint, HandlerMethod handler) throws Exception {
        TestTenant victim = organizationOwner();
        TestTenant stranger = organizationOwner();
        UUID linkId = createLink(victim);
        invite(victim);
        victim.colleague(app, WorkspaceRole.MEMBER);
        List<String> before = storedDataOf(victim);

        // An organization endpoint ignores the header: the organization comes from the login.
        if (!Arrays.asList(handler.getMethod().getParameterTypes()).contains(OrgContext.class)) {
            assertThat(send(endpoint, handler, victim, linkId, stranger.in(victim.workspaceId())).getStatus())
                    .as(endpoint + " with someone else's X-Workspace-Id").isEqualTo(403);
        }

        MockHttpServletResponse response = send(endpoint, handler, victim, linkId, stranger);
        if (endpoint.contains("{")) {
            // ADR-001: 403 for a workspace, 404 for something inside one.
            assertThat(response.getStatus()).as(endpoint + " with someone else's id")
                    .isEqualTo(endpoint.contains("{workspaceId}") ? 403 : 404);
        } else {
            assertThat(response.getStatus()).as(endpoint + " in their own workspace").isBetween(200, 299);
            assertThat(response.getContentAsString()).as(endpoint + " in their own workspace")
                    .doesNotContain(linkId.toString(), victim.workspaceId().toString(),
                            victim.organizationId().toString(), victim.userId().toString());
        }
        assertThat(storedDataOf(victim)).as("the victim's data after " + endpoint).isEqualTo(before);

        // The same request works for the owner, so it was refused above because of who sent it.
        assertThat(send(endpoint, handler, victim, linkId, victim).getStatus())
                .as(endpoint + " for its owner").isBetween(200, 299);
    }

    /** Also names the victim in query parameters, which used to decide whose data was used. */
    private MockHttpServletResponse send(String endpoint, HandlerMethod handler, TestTenant victim, UUID linkId,
                                         TestTenant caller) throws Exception {
        String[] methodAndPath = endpoint.split(" ");
        String url = methodAndPath[1].replace("/links/{id}", "/links/" + linkId)
                .replace("{workspaceId}", victim.workspaceId().toString())
                .replace("{invitationId}", invitationOf(victim).toString())
                .replace("{userId}", colleagueOf(victim).toString());
        if (url.contains("{")) {
            fail("This test doesn't know which id to use in " + endpoint + ". Add it to send().");
        }

        MockHttpServletRequestBuilder request = request(HttpMethod.valueOf(methodAndPath[0]), url).with(caller)
                .param("orgId", victim.organizationId().toString())
                .param("workspaceId", victim.workspaceId().toString())
                .param("userId", victim.userId().toString())
                .param("linkId", linkId.toString())
                .param("force", "true"); // deletes a workspace that has links
        for (MethodParameter parameter : handler.getMethodParameters()) {
            if (parameter.hasParameterAnnotation(RequestBody.class)) {
                String body = BODIES.get(parameter.getParameterType());
                assertThat(body).as("Add a valid body for " + endpoint + " to BODIES").isNotNull();
                request.contentType(MediaType.APPLICATION_JSON).content(body);
            }
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    /** For example "GET /api/v1/links/{id}". */
    private Map<String, HandlerMethod> endpoints() {
        Map<String, HandlerMethod> found = new TreeMap<>();
        mappings.getHandlerMethods().forEach((mapping, handler) -> {
            if (!handler.getBeanType().getName().startsWith("com.linkpulse.")) {
                return; // Spring Boot's /error
            }
            List<String> methods = mapping.getMethodsCondition().getMethods().stream().map(Enum::name).toList();
            for (String method : methods.isEmpty() ? List.of("GET") : methods) { // none means that all work
                mapping.getPatternValues().forEach(path -> found.put(method + " " + path, handler));
            }
        });
        return found;
    }

    /** The most powerful role, so that a refusal is never only about the role. */
    private TestTenant organizationOwner() {
        TestTenant tenant = TestTenant.create(app);
        jdbc.update("UPDATE org_members SET role = 'OWNER' WHERE user_id = ?", tenant.userId());
        return tenant;
    }

    private UUID createLink(TestTenant tenant) throws Exception {
        String link = mvc.perform(post("/api/v1/links").with(tenant).contentType(MediaType.APPLICATION_JSON)
                .content(BODIES.get(CreateLinkRequest.class)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(link, "$.id"));
    }

    private void invite(TestTenant tenant) throws Exception {
        mvc.perform(post("/api/v1/workspaces/{id}/invitations", tenant.workspaceId()).with(tenant)
                .contentType(MediaType.APPLICATION_JSON).content(BODIES.get(InviteRequest.class)))
                .andExpect(status().isCreated());
    }

    private UUID invitationOf(TestTenant tenant) {
        return jdbc.queryForObject("SELECT id FROM invitations WHERE workspace_id = ?", UUID.class, tenant.workspaceId());
    }

    private UUID colleagueOf(TestTenant tenant) {
        return jdbc.queryForObject("SELECT user_id FROM org_members WHERE organization_id = ? AND user_id <> ?",
                UUID.class, tenant.organizationId(), tenant.userId());
    }

    /** Every row of the workspace and its organization, in whichever tables there are. */
    private List<String> storedDataOf(TestTenant tenant) {
        Map<String, UUID> owners = Map.of(
                "workspace_id", tenant.workspaceId(), "organization_id", tenant.organizationId());
        return jdbc.queryForList("""
                        SELECT table_name, column_name FROM information_schema.columns
                         WHERE table_schema = 'public' AND column_name IN ('workspace_id', 'organization_id')
                         ORDER BY table_name, column_name""").stream()
                .flatMap(column -> jdbc.queryForList(
                        "SELECT to_jsonb(t)::text FROM %s t WHERE %s = ? ORDER BY 1".formatted(
                                column.get("table_name"), column.get("column_name")),
                        String.class, owners.get((String) column.get("column_name"))).stream()
                        .map(row -> column.get("table_name") + " " + row))
                .toList();
    }
}
