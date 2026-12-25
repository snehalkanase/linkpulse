package com.linkpulse.tenancy.controller;

import com.jayway.jsonpath.JsonPath;
import com.linkpulse.TestcontainersConfiguration;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.service.OrganizationService;
import com.linkpulse.tenancy.service.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Who is calling, and for which workspace: the X-Workspace-Id header selects, the database decides (ADR-001). */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TenantContextTests.Probe.class})
class TenantContextTests {

    /** Endpoints that return the context they were given. */
    @RestController
    static class Probe {

        @GetMapping({"/api/test/tenant", "/api/v1/auth/tenant-test"})
        TenantContext tenant(TenantContext tenant) {
            return tenant;
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID orgId;
    private UUID defaultWorkspace;
    private UUID userId;
    private String accessToken;

    @BeforeEach
    void register() throws Exception {
        Organization org = newOrganization();
        orgId = org.getId();
        defaultWorkspace = defaultWorkspaceOf(orgId);
        String registered = mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                        {"email":"%s@example.com","password":"password1","name":"T","organizationCode":"%s"}"""
                        .formatted(UUID.randomUUID(), org.getCode())))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        userId = UUID.fromString(JsonPath.read(registered, "$.userId"));
        accessToken = JsonPath.read(registered, "$.token");
    }

    @Test
    void memberGetsTheSelectedWorkspaceWithTheirRoleInIt() throws Exception {
        expectAccess(defaultWorkspace, "MEMBER")
                .andExpect(jsonPath("$.userId").value(userId.toString()))
                .andExpect(jsonPath("$.organizationId").value(orgId.toString()));

        UUID clients = addWorkspace(orgId);
        addMembership(clients, "VIEWER");
        expectAccess(clients, "VIEWER");
    }

    /** Whatever their membership says, and even without one. */
    @ParameterizedTest
    @ValueSource(strings = {"OWNER", "ADMIN"})
    void organizationOwnersAndAdminsAreAdminInEveryWorkspace(String orgRole) throws Exception {
        jdbc.update("UPDATE org_members SET role = ? WHERE user_id = ?", orgRole, userId);

        expectAccess(defaultWorkspace, "ADMIN");
        expectAccess(addWorkspace(orgId), "ADMIN");
    }

    @Test
    void memberCannotEnterAWorkspaceTheyWereNotAddedTo() throws Exception {
        expectNoAccess(addWorkspace(orgId));
    }

    /** The same answer for both, so that nobody can find out which workspaces exist. */
    @ParameterizedTest
    @ValueSource(strings = {"MEMBER", "OWNER"})
    void nobodyEntersAnotherOrganizationsWorkspaceOrOneThatDoesNotExist(String orgRole) throws Exception {
        jdbc.update("UPDATE org_members SET role = ? WHERE user_id = ?", orgRole, userId);

        expectNoAccess(defaultWorkspaceOf(newOrganization().getId()));
        expectNoAccess(UUID.randomUUID());
    }

    /** Even if their membership of the workspace was left behind, and their token is still valid. */
    @Test
    void someoneRemovedFromTheOrganizationHasNoAccess() throws Exception {
        jdbc.update("DELETE FROM org_members WHERE user_id = ?", userId);

        expectNoAccess(defaultWorkspace);
    }

    @Test
    void theHeaderIsRequired() throws Exception {
        mvc.perform(get("/api/test/tenant").header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("The X-Workspace-Id header is required."));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "default", "' OR 1=1"})
    void theHeaderMustBeAWorkspaceId(String value) throws Exception {
        tenant(value).andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void requestParametersCannotChangeTheContext() throws Exception {
        mvc.perform(get("/api/test/tenant").header("Authorization", "Bearer " + accessToken)
                        .header("X-Workspace-Id", defaultWorkspace)
                        .param("workspaceId", UUID.randomUUID().toString())
                        .param("userId", UUID.randomUUID().toString()).param("role", "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workspaceId").value(defaultWorkspace.toString()))
                .andExpect(jsonPath("$.userId").value(userId.toString()))
                .andExpect(jsonPath("$.role").value("MEMBER"));
    }

    /** An endpoint that is public by mistake still doesn't work without a login. */
    @Test
    void thereIsNoContextWithoutALogin() throws Exception {
        mvc.perform(get("/api/v1/auth/tenant-test").header("X-Workspace-Id", defaultWorkspace))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("You need to log in to do this."));
    }

    private ResultActions expectAccess(UUID workspaceId, String role) throws Exception {
        return tenant(workspaceId.toString()).andExpect(status().isOk())
                .andExpect(jsonPath("$.workspaceId").value(workspaceId.toString()))
                .andExpect(jsonPath("$.role").value(role));
    }

    private void expectNoAccess(UUID workspaceId) throws Exception {
        tenant(workspaceId.toString()).andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("You don't have access to this workspace."));
    }

    private ResultActions tenant(String workspaceHeader) throws Exception {
        return mvc.perform(get("/api/test/tenant").header("Authorization", "Bearer " + accessToken)
                .header("X-Workspace-Id", workspaceHeader));
    }

    private Organization newOrganization() {
        Organization org = new Organization();
        org.setName("Tenant");
        org.setCode("TC" + UUID.randomUUID().toString().substring(0, 8));
        return organizationService.createOrganization(org);
    }

    private UUID defaultWorkspaceOf(UUID organizationId) {
        return jdbc.queryForObject("SELECT id FROM workspaces WHERE organization_id = ? AND slug = 'default'",
                UUID.class, organizationId);
    }

    private UUID addWorkspace(UUID organizationId) {
        return jdbc.queryForObject(
                "INSERT INTO workspaces (organization_id, name, slug) VALUES (?, 'Clients', 'clients') RETURNING id",
                UUID.class, organizationId);
    }

    private void addMembership(UUID workspaceId, String role) {
        jdbc.update("INSERT INTO memberships (workspace_id, user_id, role) VALUES (?, ?, ?)",
                workspaceId, userId, role);
    }
}
