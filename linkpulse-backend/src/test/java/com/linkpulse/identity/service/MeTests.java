package com.linkpulse.identity.service;

import com.jayway.jsonpath.JsonPath;
import com.linkpulse.TestcontainersConfiguration;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.service.OrganizationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** GET /api/v1/me: everything the web app needs to start. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MeTests {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private JdbcTemplate jdbc;

    private final String email = UUID.randomUUID() + "@example.com";
    private UUID orgId;
    private UUID userId;
    private String accessToken;

    @BeforeEach
    void register() throws Exception {
        Organization org = newOrganization("Acme");
        orgId = org.getId();
        String registered = mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                        {"email":"%s","password":"password1","name":"Ann","organizationCode":"%s"}"""
                        .formatted(email, org.getCode())))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        userId = UUID.fromString(JsonPath.read(registered, "$.userId"));
        accessToken = JsonPath.read(registered, "$.token");
    }

    /** STRICT: no other fields, such as the password hash or the code that lets anyone join. */
    @Test
    void returnsTheUserTheirOrganizationAndTheirWorkspaces() throws Exception {
        UUID workspaceId = jdbc.queryForObject(
                "SELECT id FROM workspaces WHERE organization_id = ?", UUID.class, orgId);

        me().andExpect(status().isOk()).andExpect(content().json("""
                {
                  "user": {"id": "%s", "email": "%s", "name": "Ann"},
                  "organization": {"id": "%s", "name": "Acme", "role": "MEMBER"},
                  "workspaces": [{"id": "%s", "name": "Default", "slug": "default", "role": "MEMBER"}]
                }""".formatted(userId, email, orgId, workspaceId), JsonCompareMode.STRICT));
    }

    @Test
    void membersSeeOnlyTheWorkspacesTheyBelongTo() throws Exception {
        addWorkspace(orgId, "Not mine");
        addToWorkspace(addWorkspace(orgId, "Clients"), "VIEWER");

        me().andExpect(jsonPath("$.workspaces[*].name", contains("Clients", "Default")))
                .andExpect(jsonPath("$.workspaces[*].role", contains("VIEWER", "MEMBER")));
    }

    /** ADR-001: they act as ADMIN everywhere, whatever their membership says and even without one. */
    @Test
    void ownersAndAdminsSeeEveryWorkspaceAsAdmin() throws Exception {
        addWorkspace(orgId, "Clients");

        for (String role : new String[]{"OWNER", "ADMIN"}) {
            // The access token still says MEMBER; the database decides.
            jdbc.update("UPDATE org_members SET role = ? WHERE user_id = ?", role, userId);

            me().andExpect(jsonPath("$.organization.role").value(role))
                    .andExpect(jsonPath("$.workspaces[*].name", contains("Clients", "Default")))
                    .andExpect(jsonPath("$.workspaces[*].role", contains("ADMIN", "ADMIN")));
        }
    }

    @Test
    void workspacesOfOtherOrganizationsAreNotListed() throws Exception {
        UUID otherOrg = newOrganization("Other").getId();
        addToWorkspace(addWorkspace(otherOrg, "Theirs"), "ADMIN");

        me().andExpect(jsonPath("$.workspaces[*].name", contains("Default")));
        jdbc.update("UPDATE org_members SET role = 'OWNER' WHERE user_id = ?", userId);
        me().andExpect(jsonPath("$.workspaces[*].name", contains("Default")));
    }

    @Test
    void someoneWhoIsNoLongerAMemberGets403() throws Exception {
        jdbc.update("DELETE FROM org_members WHERE user_id = ?", userId);

        me().andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("You are no longer a member of this organization."));
    }

    /** Their access token is valid until it expires. */
    @Test
    void aDeletedUserGets401() throws Exception {
        jdbc.update("DELETE FROM users WHERE id = ?", userId);

        me().andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    private ResultActions me() throws Exception {
        return mvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + accessToken));
    }

    private Organization newOrganization(String name) {
        Organization org = new Organization();
        org.setName(name);
        org.setCode("ME" + UUID.randomUUID().toString().substring(0, 8));
        return organizationService.createOrganization(org);
    }

    private UUID addWorkspace(UUID organizationId, String name) {
        return jdbc.queryForObject(
                "INSERT INTO workspaces (organization_id, name, slug) VALUES (?, ?, ?) RETURNING id",
                UUID.class, organizationId, name, name.toLowerCase().replace(' ', '-'));
    }

    private void addToWorkspace(UUID workspaceId, String role) {
        jdbc.update("INSERT INTO memberships (workspace_id, user_id, role) VALUES (?, ?, ?)",
                workspaceId, userId, role);
    }
}
