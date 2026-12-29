package com.linkpulse.tenancy.controller;

import com.jayway.jsonpath.JsonPath;
import com.linkpulse.TestTenant;
import com.linkpulse.TestcontainersConfiguration;
import com.linkpulse.tenancy.entity.WorkspaceRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** /api/v1/orgs/current: the caller's own organization, and what each role may do with it (ADR-001). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class OrganizationTests {

    private static final String CURRENT = "/api/v1/orgs/current";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ApplicationContext app;

    @Autowired
    private JdbcTemplate jdbc;

    private TestTenant member;
    private TestTenant admin;
    private TestTenant owner;

    @BeforeEach
    void createOrganization() {
        member = TestTenant.create(app);
        admin = colleagueWithOrgRole("ADMIN");
        owner = colleagueWithOrgRole("OWNER");
    }

    /** Only these fields: the entity was returned before, with everything in it (BUG-05). */
    @Test
    void everyMemberSeesTheirOwnOrganization() throws Exception {
        for (TestTenant caller : List.of(member, admin, owner)) {
            mvc.perform(get(CURRENT).with(caller)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.keys()", containsInAnyOrder("id", "name", "createdAt")))
                    .andExpect(jsonPath("$.id").value(member.organizationId().toString()))
                    .andExpect(jsonPath("$.name").value("Test tenant"));
        }
    }

    @Test
    void ownersAndAdminsCanRenameIt() throws Exception {
        for (TestTenant caller : List.of(admin, owner)) {
            String name = "Renamed by " + caller.userId();
            rename(caller, "{\"name\":\"" + name + "\"}").andExpect(status().isOk())
                    .andExpect(jsonPath("$.name").value(name));
            mvc.perform(get(CURRENT).with(member)).andExpect(jsonPath("$.name").value(name));
        }
    }

    @Test
    void nothingButTheNameCanBeChanged() throws Exception {
        Map<String, Object> before = storedOrganization();

        rename(owner, """
                {"name":"New","id":"%s","planType":"ENTERPRISE","code":"MINE",
                 "createdAt":"2000-01-01T00:00:00Z","deletedAt":"2000-01-01T00:00:00Z"}"""
                .formatted(UUID.randomUUID())).andExpect(status().isOk());

        Map<String, Object> after = storedOrganization();
        assertThat(after).containsEntry("name", "New");
        for (String column : List.of("id", "plan_type", "code", "created_at", "deleted_at")) {
            assertThat(after.get(column)).as(column).isEqualTo(before.get(column));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"name\":null}", "{\"name\":\" \"}", "{\"name\":\"256 characters\"}"})
    void theNameMustBeValid(String body) throws Exception {
        rename(owner, body.replace("256 characters", "x".repeat(256))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.name").isNotEmpty());
    }

    @Test
    void membersCannotRenameItAndOnlyOwnersCanDeleteIt() throws Exception {
        Map<String, Object> before = storedOrganization();

        expectForbidden(rename(member, "{\"name\":\"Mine\"}"));
        expectForbidden(mvc.perform(delete(CURRENT).with(member)));
        expectForbidden(mvc.perform(delete(CURRENT).with(admin)));

        assertThat(storedOrganization()).isEqualTo(before);
    }

    @Test
    void someoneWhoWasRemovedHasNoAccess() throws Exception {
        jdbc.update("DELETE FROM org_members WHERE user_id = ?", owner.userId());

        mvc.perform(get(CURRENT).with(owner)).andExpect(status().isForbidden());
        mvc.perform(delete(CURRENT).with(owner)).andExpect(status().isForbidden());
    }

    @Test
    void deletingItEndsAllAccess() throws Exception {
        MockHttpServletResponse session = login(member);
        TestTenant stranger = TestTenant.create(app);

        mvc.perform(delete(CURRENT).with(owner)).andExpect(status().isNoContent());

        for (TestTenant caller : List.of(member, admin, owner)) { // their access tokens are still valid
            for (String path : List.of(CURRENT, "/api/v1/me", "/api/v1/workspaces", "/api/v1/links")) {
                mvc.perform(get(path).with(caller)).andExpect(status().isForbidden());
            }
        }
        assertThat(login(member).getStatus()).isEqualTo(403);
        mvc.perform(post("/api/v1/auth/refresh").cookie(session.getCookie("refresh_token")))
                .andExpect(status().isForbidden());
        mvc.perform(get(CURRENT).with(stranger)).andExpect(status().isOk());
    }

    /** Nobody could switch them off any more. */
    @Test
    void theShortLinksOfADeletedOrganizationStopWorking() throws Exception {
        String shortCode = createLink();
        mvc.perform(get("/{code}", shortCode)).andExpect(status().isFound());

        mvc.perform(delete(CURRENT).with(owner)).andExpect(status().isNoContent());

        mvc.perform(get("/{code}", shortCode)).andExpect(status().isGone());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM link_clicks c JOIN links l ON l.id = c.link_id"
                + " WHERE l.short_url = ?", Long.class, shortCode)).isEqualTo(1);
    }

    /** A soft delete: everything is still there, in case it was a mistake. */
    @Test
    void aDeletedOrganizationCanBeRestoredInTheDatabase() throws Exception {
        String shortCode = createLink();
        mvc.perform(delete(CURRENT).with(owner)).andExpect(status().isNoContent());

        assertThat(jdbc.update("UPDATE organizations SET deleted_at = NULL WHERE id = ? AND deleted_at IS NOT NULL",
                owner.organizationId())).isEqualTo(1);

        mvc.perform(get("/{code}", shortCode)).andExpect(status().isFound());
        mvc.perform(get("/api/v1/links").with(member)).andExpect(jsonPath("$.totalItems").value(1));
        mvc.perform(get(CURRENT).with(owner)).andExpect(status().isOk());
    }

    /** It listed every organization on the platform, and took any field from the client (BUG-05, 07, 08). */
    @Test
    void theOldEndpointsAreGone() throws Exception {
        mvc.perform(get("/api/organizations").with(owner)).andExpect(status().isNotFound());
        mvc.perform(post("/api/organizations").with(owner).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
    }

    private TestTenant colleagueWithOrgRole(String role) {
        TestTenant colleague = member.colleague(app, WorkspaceRole.MEMBER);
        jdbc.update("UPDATE org_members SET role = ? WHERE user_id = ?", role, colleague.userId());
        return colleague;
    }

    private ResultActions rename(TestTenant caller, String body) throws Exception {
        return mvc.perform(patch(CURRENT).with(caller).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static void expectForbidden(ResultActions result) throws Exception {
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("You don't have permission to do this."));
    }

    private MockHttpServletResponse login(TestTenant tenant) throws Exception {
        String email = jdbc.queryForObject("SELECT email FROM users WHERE id = ?", String.class, tenant.userId());
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"password1\"}"))
                .andReturn().getResponse();
    }

    private String createLink() throws Exception {
        return JsonPath.read(mvc.perform(post("/api/v1/links").with(member).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalUrl\":\"https://example.com\"}")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.shortCode");
    }

    private Map<String, Object> storedOrganization() {
        return jdbc.queryForMap("SELECT * FROM organizations WHERE id = ?", member.organizationId());
    }
}
