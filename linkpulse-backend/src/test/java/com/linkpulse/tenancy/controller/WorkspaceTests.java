package com.linkpulse.tenancy.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import com.linkpulse.TestTenant;
import com.linkpulse.TestcontainersConfiguration;
import com.linkpulse.tenancy.entity.WorkspaceRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** /api/v1/workspaces: the workspaces of the caller's organization, and what each role may do with them (ADR-001). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class WorkspaceTests {

    private static final String WORKSPACES = "/api/v1/workspaces";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ApplicationContext app;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper json;

    /** All four are in the same organization and its default workspace. */
    private TestTenant member;
    private TestTenant workspaceAdmin;
    private TestTenant orgAdmin;
    private TestTenant owner;

    @BeforeEach
    void createOrganization() {
        member = TestTenant.create(app);
        workspaceAdmin = member.colleague(app, WorkspaceRole.ADMIN);
        orgAdmin = colleagueWithOrgRole("ADMIN");
        owner = colleagueWithOrgRole("OWNER");
    }

    @Test
    void ownersAndAdminsCreateWorkspacesAndCanUseThem() throws Exception {
        for (TestTenant caller : List.of(orgAdmin, owner)) {
            String slug = "clients-" + caller.userId();
            String created = create(caller, "Clients", slug).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.keys()", containsInAnyOrder("id", "name", "slug", "role", "organizationName")))
                    .andExpect(jsonPath("$.name").value("Clients"))
                    .andExpect(jsonPath("$.slug").value(slug))
                    .andExpect(jsonPath("$.role").value("ADMIN"))
                    .andReturn().getResponse().getContentAsString();

            createLink(caller.in(UUID.fromString(JsonPath.read(created, "$.id"))));
        }
    }

    @Test
    void everyoneListsOnlyTheWorkspacesTheyCanUse() throws Exception {
        UUID clients = createWorkspace("Clients", "clients");
        createWorkspace("Secret", "secret");
        jdbc.update("INSERT INTO memberships (workspace_id, user_id, role) VALUES (?, ?, 'VIEWER')",
                clients, member.userId());

        mvc.perform(get(WORKSPACES).with(member)).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", contains("Clients", "Default")))
                .andExpect(jsonPath("$[*].role", contains("VIEWER", "MEMBER")));
        mvc.perform(get(WORKSPACES).with(owner))
                .andExpect(jsonPath("$[*].name", contains("Clients", "Default", "Secret")))
                .andExpect(jsonPath("$[*].role", contains("ADMIN", "ADMIN", "ADMIN")));
    }

    @Test
    void aWorkspaceIsOnlyShownToThoseWhoCanUseIt() throws Exception {
        for (TestTenant caller : List.of(member, member.colleague(app, WorkspaceRole.VIEWER), owner)) {
            mvc.perform(get(path(member.workspaceId())).with(caller)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(member.workspaceId().toString()))
                    .andExpect(jsonPath("$.slug").value("default"));
        }

        expectNoAccess(member, createWorkspace("Clients", "clients"));
        expectNoAccess(owner, TestTenant.create(app).workspaceId());
        expectNoAccess(owner, UUID.randomUUID());
    }

    /** The web app sends the header with every request, whichever workspace it is showing settings for. */
    @Test
    void theIdInThePathCountsInsteadOfTheHeader() throws Exception {
        UUID clients = createWorkspace("Clients", "clients");

        mvc.perform(get(path(clients)).with(owner)).andExpect(jsonPath("$.name").value("Clients"));
        mvc.perform(get(path(clients)).with(member)).andExpect(status().isForbidden());
        mvc.perform(get(path(clients)).header("Authorization", "Bearer " + owner.accessToken()))
                .andExpect(status().isOk());
        mvc.perform(get(WORKSPACES + "/not-an-id").with(owner)).andExpect(status().isBadRequest());
    }

    @Test
    void adminsOfTheWorkspaceOrTheOrganizationCanRenameIt() throws Exception {
        for (TestTenant caller : List.of(workspaceAdmin, orgAdmin, owner)) {
            String name = "Renamed by " + caller.userId();
            change(caller, Map.of("name", name)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.name").value(name))
                    .andExpect(jsonPath("$.slug").value("default"))
                    .andExpect(jsonPath("$.role").value("ADMIN"));
            mvc.perform(get(path(member.workspaceId())).with(member)).andExpect(jsonPath("$.name").value(name));
        }
        change(owner, Map.of("slug", "main")).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Renamed by " + owner.userId()))
                .andExpect(jsonPath("$.slug").value("main"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"name\":null,\"slug\":null}"})
    void whatIsLeftOutStaysTheSame(String body) throws Exception {
        Map<String, Object> before = stored(member.workspaceId());

        mvc.perform(patch(path(member.workspaceId())).with(owner).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());

        assertThat(stored(member.workspaceId())).isEqualTo(before);
    }

    @Test
    void nothingElseCanBeChanged() throws Exception {
        Map<String, Object> before = stored(member.workspaceId());

        change(owner, Map.of("name", "New", "id", UUID.randomUUID(), "organizationId", UUID.randomUUID(),
                "createdAt", "2000-01-01T00:00:00Z", "deletedAt", "2000-01-01T00:00:00Z")).andExpect(status().isOk());

        Map<String, Object> after = stored(member.workspaceId());
        assertThat(after).containsEntry("name", "New");
        for (String column : List.of("id", "organization_id", "slug", "created_at", "deleted_at")) {
            assertThat(after.get(column)).as(column).isEqualTo(before.get(column));
        }
    }

    @Test
    void whoeverMayNotManageWorkspacesIsRefused() throws Exception {
        Map<String, Object> before = stored(member.workspaceId());
        TestTenant viewer = member.colleague(app, WorkspaceRole.VIEWER);

        for (TestTenant caller : List.of(viewer, member, workspaceAdmin)) {
            expectForbidden(create(caller, "Mine", "mine"));
            expectForbidden(mvc.perform(delete(path(member.workspaceId())).with(caller)));
        }
        for (TestTenant caller : List.of(viewer, member)) {
            expectForbidden(change(caller, Map.of("name", "Mine")));
        }

        assertThat(stored(member.workspaceId())).isEqualTo(before);
        mvc.perform(get(WORKSPACES).with(owner)).andExpect(jsonPath("$.length()").value(1));
    }

    /** Their login is for their own organization, but the workspace's organization decides. */
    @Test
    void anOwnerOfAnotherOrganizationNeedsARoleInThisOne() throws Exception {
        TestTenant guest = TestTenant.create(app);
        jdbc.update("UPDATE org_members SET role = 'OWNER' WHERE user_id = ?", guest.userId());
        jdbc.update("INSERT INTO org_members (organization_id, user_id, role) VALUES (?, ?, 'MEMBER')",
                member.organizationId(), guest.userId());
        jdbc.update("INSERT INTO memberships (workspace_id, user_id, role) VALUES (?, ?, 'ADMIN')",
                member.workspaceId(), guest.userId());

        mvc.perform(get(path(member.workspaceId())).with(guest)).andExpect(jsonPath("$.role").value("ADMIN"));
        expectForbidden(mvc.perform(delete(path(member.workspaceId())).with(guest)));
    }

    static Stream<String> invalidSlugs() {
        return Stream.of("", " ", "Clients", "my clients", "-clients", "clients-", "my--clients", "my_clients",
                "käufer", "clients/1", "clients\n", "x".repeat(64), "x-".repeat(100_000) + "x");
    }

    @ParameterizedTest
    @MethodSource("invalidSlugs")
    void slugsAreLowerCaseWordsWithHyphens(String slug) throws Exception {
        create(owner, "Clients", slug).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.slug", containsString("lower-case")));
        change(owner, Map.of("slug", slug)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.slug", containsString("lower-case")));
    }

    @Test
    void ordinarySlugsAreAccepted() throws Exception {
        for (String slug : List.of("a", "2027", "spring-sale-2027", "x".repeat(63))) {
            create(owner, "Clients", slug).andExpect(status().isCreated());
        }
    }

    @Test
    void theNameMustBeValid() throws Exception {
        for (String name : List.of("", " ", "x".repeat(256))) {
            create(owner, name, "clients").andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.name").isNotEmpty());
            change(owner, Map.of("name", name)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.name").isNotEmpty());
        }
        mvc.perform(post(WORKSPACES).with(owner).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.keys()", containsInAnyOrder("name", "slug")));
    }

    @Test
    void aSlugIsUniqueWithinTheOrganization() throws Exception {
        createWorkspace("Clients", "clients");

        for (ResultActions second : List.of(create(owner, "Other", "clients"),
                change(owner, Map.of("slug", "clients")))) {
            second.andExpect(status().isConflict())
                    .andExpect(jsonPath("$.detail").value("Another workspace already uses the slug 'clients'."));
        }
        change(owner, Map.of("name", "Same slug", "slug", "default")).andExpect(status().isOk());

        TestTenant elsewhere = TestTenant.create(app);
        jdbc.update("UPDATE org_members SET role = 'OWNER' WHERE user_id = ?", elsewhere.userId());
        create(elsewhere, "Clients", "clients").andExpect(status().isCreated());
    }

    /** Both can pass the check before either is saved, so the database has the last word. */
    @RepeatedTest(5)
    void twoCreatedAtOnceCannotShareASlug() throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        Callable<Integer> request = () -> {
            start.await();
            return create(owner, "Clients", "clients").andReturn().getResponse().getStatus();
        };
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> results = List.of(threads.submit(request), threads.submit(request));
            assertThat(List.of(results.get(0).get(), results.get(1).get())).containsExactlyInAnyOrder(201, 409);
        }
        mvc.perform(get(WORKSPACES).with(owner)).andExpect(jsonPath("$[*].slug", contains("clients", "default")));
    }

    @Test
    void aDeletedWorkspaceIsGoneAndItsSlugIsFree() throws Exception {
        for (TestTenant caller : List.of(orgAdmin, owner)) {
            UUID clients = createWorkspace("Clients", "clients");
            mvc.perform(delete(path(clients)).with(caller)).andExpect(status().isNoContent());

            expectNoAccess(caller, clients);
            mvc.perform(get("/api/v1/links").with(caller.in(clients))).andExpect(status().isForbidden());
            mvc.perform(delete(path(clients)).with(caller)).andExpect(status().isForbidden());
            mvc.perform(get(WORKSPACES).with(caller)).andExpect(jsonPath("$[*].slug", contains("default")));
        }
    }

    @Test
    void membersLoseADeletedWorkspaceToo() throws Exception {
        mvc.perform(delete(path(member.workspaceId())).with(owner)).andExpect(status().isNoContent());

        expectNoAccess(member, member.workspaceId());
        mvc.perform(get(WORKSPACES).with(member)).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/me").with(member)).andExpect(status().isOk())
                .andExpect(jsonPath("$.workspaces.length()").value(0));
        createWorkspace("Fresh start", "default"); // so nobody is locked out, even without any workspace
    }

    @Test
    void aWorkspaceWithLinksIsOnlyDeletedByForce() throws Exception {
        String shortCode = createLink(member);
        Map<String, Object> before = stored(member.workspaceId());

        for (String query : List.of("", "?force=false")) {
            mvc.perform(delete(path(member.workspaceId()) + query).with(owner)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.detail", containsString("force=true")));
        }
        assertThat(stored(member.workspaceId())).isEqualTo(before);
        mvc.perform(get("/{code}", shortCode)).andExpect(status().isFound());

        mvc.perform(delete(path(member.workspaceId()) + "?force=true").with(owner)).andExpect(status().isNoContent());
        mvc.perform(get("/{code}", shortCode)).andExpect(status().isGone());
    }

    /** A soft delete, so the links, their clicks and the short codes are still there. */
    @Test
    void aDeletedWorkspaceCanBeRestoredInTheDatabase() throws Exception {
        String shortCode = createLink(member);
        mvc.perform(get("/{code}", shortCode)).andExpect(status().isFound());
        mvc.perform(delete(path(member.workspaceId()) + "?force=true").with(owner)).andExpect(status().isNoContent());

        assertThat(jdbc.update("UPDATE workspaces SET deleted_at = NULL WHERE id = ? AND deleted_at IS NOT NULL",
                member.workspaceId())).isEqualTo(1);

        mvc.perform(get("/api/v1/links").with(member))
                .andExpect(jsonPath("$.items[0].shortCode").value(shortCode))
                .andExpect(jsonPath("$.items[0].totalClicks").value(1));
        mvc.perform(get("/{code}", shortCode)).andExpect(status().isFound());
    }

    private TestTenant colleagueWithOrgRole(String role) {
        TestTenant colleague = member.colleague(app, WorkspaceRole.VIEWER);
        jdbc.update("UPDATE org_members SET role = ? WHERE user_id = ?", role, colleague.userId());
        return colleague;
    }

    private static String path(UUID workspaceId) {
        return WORKSPACES + "/" + workspaceId;
    }

    private ResultActions create(TestTenant caller, String name, String slug) throws Exception {
        return mvc.perform(post(WORKSPACES).with(caller).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("name", name, "slug", slug))));
    }

    private UUID createWorkspace(String name, String slug) throws Exception {
        return UUID.fromString(JsonPath.read(create(owner, name, slug).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id"));
    }

    /** Of the workspace that all four are in. */
    private ResultActions change(TestTenant caller, Map<String, Object> changes) throws Exception {
        return mvc.perform(patch(path(member.workspaceId())).with(caller).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(changes)));
    }

    private String createLink(TestTenant caller) throws Exception {
        return JsonPath.read(mvc.perform(post("/api/v1/links").with(caller).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalUrl\":\"https://example.com\"}")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.shortCode");
    }

    private void expectNoAccess(TestTenant caller, UUID workspaceId) throws Exception {
        mvc.perform(get(path(workspaceId)).with(caller)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("You don't have access to this workspace."));
    }

    private static void expectForbidden(ResultActions result) throws Exception {
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("You don't have permission to do this."));
    }

    private Map<String, Object> stored(UUID workspaceId) {
        return jdbc.queryForMap("SELECT * FROM workspaces WHERE id = ?", workspaceId);
    }
}
