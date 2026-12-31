package com.linkpulse.tenancy.controller;

import com.jayway.jsonpath.JsonPath;
import com.linkpulse.TestTenant;
import com.linkpulse.TestcontainersConfiguration;
import com.linkpulse.tenancy.entity.WorkspaceRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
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
import org.springframework.mail.MailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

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

/** Who is in a workspace, and changing that (ADR-001). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MemberTests {

    /** Inviting someone again sends an email. */
    @MockitoBean
    private MailSender mailSender;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ApplicationContext app;

    @Autowired
    private JdbcTemplate jdbc;

    /** The workspace's only admin: this organization has no owner, like some that are older than ADR-001. */
    private TestTenant admin;
    private TestTenant member;

    @BeforeEach
    void createWorkspace() {
        member = TestTenant.create(app);
        admin = member.colleague(app, WorkspaceRole.ADMIN);
    }

    @Test
    void theListShowsEveryoneWhoCanUseTheWorkspace() throws Exception {
        TestTenant owner = colleagueWithOrgRole("OWNER");
        jdbc.update("DELETE FROM memberships WHERE user_id = ?", owner.userId());
        TestTenant orgAdmin = colleagueWithOrgRole("ADMIN"); // whose membership still says VIEWER
        colleagueInAnotherWorkspace();
        TestTenant.create(app);
        name(owner, "Ann");
        name(admin, "bob");
        name(orgAdmin, "Cleo");
        name(member, "Dan");

        list(admin).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].keys()",
                        containsInAnyOrder("userId", "name", "email", "role", "organizationRole")))
                .andExpect(jsonPath("$[*].userId", contains(owner.userId().toString(), admin.userId().toString(),
                        orgAdmin.userId().toString(), member.userId().toString())))
                .andExpect(jsonPath("$[*].name", contains("Ann", "bob", "Cleo", "Dan")))
                .andExpect(jsonPath("$[*].role", contains("ADMIN", "ADMIN", "ADMIN", "MEMBER")))
                .andExpect(jsonPath("$[*].organizationRole", contains("OWNER", "MEMBER", "ADMIN", "MEMBER")))
                .andExpect(jsonPath("$[3].email").value(emailOf(member)));
    }

    @Test
    void onlyAdminsManageMembers() throws Exception {
        TestTenant viewer = member.colleague(app, WorkspaceRole.VIEWER);
        for (TestTenant caller : List.of(viewer, member)) {
            for (ResultActions refused : List.of(list(caller), changeRole(caller, caller, "ADMIN"),
                    changeRole(caller, admin, "VIEWER"), remove(caller, admin), remove(caller, caller))) {
                refused.andExpect(status().isForbidden())
                        .andExpect(jsonPath("$.detail").value("You don't have permission to do this."));
            }
        }
        assertThat(roleOf(viewer)).containsExactly("VIEWER");
        assertThat(roleOf(member)).containsExactly("MEMBER");
        assertThat(roleOf(admin)).containsExactly("ADMIN");

        for (TestTenant caller : List.of(admin, colleagueWithOrgRole("ADMIN"), colleagueWithOrgRole("OWNER"))) {
            TestTenant colleague = member.colleague(app, WorkspaceRole.MEMBER);
            list(caller).andExpect(status().isOk());
            changeRole(caller, colleague, "VIEWER").andExpect(status().isOk());
            remove(caller, colleague).andExpect(status().isNoContent());
        }
    }

    /** Although the access token stays the same. */
    @Test
    void aNewRoleAppliesAtOnce() throws Exception {
        createLink(member).andExpect(status().isCreated());

        changeRole(admin, member, "VIEWER").andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(member.userId().toString()))
                .andExpect(jsonPath("$.email").value(emailOf(member)))
                .andExpect(jsonPath("$.role").value("VIEWER"))
                .andExpect(jsonPath("$.organizationRole").value("MEMBER"));
        createLink(member).andExpect(status().isForbidden());
        list(member).andExpect(status().isForbidden());

        changeRole(admin, member, "ADMIN").andExpect(status().isOk());
        list(member).andExpect(status().isOk());
    }

    @Test
    void aRemovedMemberLosesAccessAtOnceButTheirLinksStay() throws Exception {
        String link = createLink(member).andReturn().getResponse().getContentAsString();
        UUID otherWorkspace = addWorkspace("Other");
        addToWorkspace(otherWorkspace, member);

        remove(admin, member).andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/links").with(member)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/me").with(member)).andExpect(status().isOk())
                .andExpect(jsonPath("$.workspaces[*].id", contains(otherWorkspace.toString())));
        list(admin).andExpect(jsonPath("$[*].userId", contains(admin.userId().toString())));
        mvc.perform(get("/{code}", (String) JsonPath.read(link, "$.shortCode"))).andExpect(status().isFound());
        mvc.perform(get("/api/v1/links/{id}", (String) JsonPath.read(link, "$.id")).with(admin))
                .andExpect(status().isOk());
        remove(admin, member).andExpect(status().isNotFound());
    }

    @Test
    void aRemovedMemberCanBeInvitedAgain() throws Exception {
        remove(admin, member).andExpect(status().isNoContent());

        mvc.perform(post("/api/v1/workspaces/{id}/invitations", admin.workspaceId()).with(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"role\":\"VIEWER\"}".formatted(emailOf(member))))
                .andExpect(status().isCreated());
    }

    /** They can use every workspace, whatever their membership says. This also protects the last owner. */
    @ParameterizedTest
    @ValueSource(strings = {"OWNER", "ADMIN"})
    void ownersAndAdminsOfTheOrganizationCannotBeChangedHere(String orgRole) throws Exception {
        TestTenant withMembership = colleagueWithOrgRole(orgRole);
        TestTenant without = colleagueWithOrgRole(orgRole);
        jdbc.update("DELETE FROM memberships WHERE user_id = ?", without.userId());

        for (TestTenant target : List.of(withMembership, without)) {
            for (TestTenant caller : List.of(admin, target)) {
                for (ResultActions refused : List.of(changeRole(caller, target, "VIEWER"), remove(caller, target))) {
                    refused.andExpect(status().isConflict())
                            .andExpect(jsonPath("$.detail", containsString("of the organization")));
                }
            }
            list(target).andExpect(status().isOk());
        }
        assertThat(roleOf(withMembership)).containsExactly("VIEWER");
        assertThat(roleOf(without)).isEmpty();
    }

    @Test
    void theLastAdminCannotLeaveOrStepDown() throws Exception {
        for (ResultActions refused : List.of(changeRole(admin, admin, "MEMBER"), changeRole(admin, admin, "VIEWER"),
                remove(admin, admin))) {
            refused.andExpect(status().isConflict())
                    .andExpect(jsonPath("$.detail", containsString("at least one admin")));
        }
        changeRole(admin, admin, "ADMIN").andExpect(status().isOk());

        changeRole(admin, member, "ADMIN").andExpect(status().isOk());
        remove(admin, admin).andExpect(status().isNoContent());
        list(admin).andExpect(status().isForbidden());
        remove(member, member).andExpect(status().isConflict());
    }

    /** An owner or admin of the organization can still manage the workspace. */
    @ParameterizedTest
    @ValueSource(strings = {"OWNER", "ADMIN"})
    void theLastAdminCanLeaveIfTheOrganizationHasOne(String orgRole) throws Exception {
        TestTenant orgAdmin = colleagueWithOrgRole(orgRole);

        remove(admin, admin).andExpect(status().isNoContent());

        list(orgAdmin).andExpect(jsonPath("$[*].userId",
                containsInAnyOrder(orgAdmin.userId().toString(), member.userId().toString())));
    }

    /** An admin of another workspace of the same organization doesn't count. */
    @Test
    void anAdminElsewhereDoesNotReplaceTheLastAdmin() throws Exception {
        TestTenant elsewhere = colleagueInAnotherWorkspace();
        jdbc.update("UPDATE memberships SET role = 'ADMIN' WHERE user_id = ?", elsewhere.userId());

        remove(admin, admin).andExpect(status().isConflict());
    }

    /** Each still sees the other as an admin when the requests start. */
    @RepeatedTest(5)
    void twoAdminsCannotRemoveEachOther() throws Exception {
        changeRole(admin, member, "ADMIN").andExpect(status().isOk());
        CyclicBarrier start = new CyclicBarrier(2);
        Callable<Integer> first = () -> {
            start.await();
            return remove(admin, member).andReturn().getResponse().getStatus();
        };
        Callable<Integer> second = () -> {
            start.await();
            return changeRole(member, admin, "VIEWER").andReturn().getResponse().getStatus();
        };

        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> results = List.of(threads.submit(first), threads.submit(second));
            List<Integer> statuses = List.of(results.get(0).get(), results.get(1).get());
            assertThat(statuses).as("one works").containsAnyOf(200, 204);
            assertThat(statuses).as("the other doesn't").containsAnyOf(403, 409);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM memberships WHERE workspace_id = ? AND role = 'ADMIN'",
                Integer.class, admin.workspaceId())).isEqualTo(1);
    }

    @Test
    void onlyPeopleInThisWorkspaceCanBeChanged() throws Exception {
        TestTenant stranger = TestTenant.create(app);
        TestTenant elsewhere = colleagueInAnotherWorkspace();

        for (UUID userId : List.of(stranger.userId(), elsewhere.userId(), UUID.randomUUID())) {
            mvc.perform(patch(path(admin, userId)).with(admin).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"role\":\"VIEWER\"}")).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.detail").value("Member not found."));
            mvc.perform(delete(path(admin, userId)).with(admin)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.detail").value("Member not found."));
        }
        assertThat(roleOf(stranger)).containsExactly("MEMBER");
        assertThat(roleOf(elsewhere)).containsExactly("MEMBER");
    }

    @Test
    void theRoleMustBeAWorkspaceRole() throws Exception {
        mvc.perform(patch(path(admin, member.userId())).with(admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.role").isNotEmpty());
        changeRole(admin, member, "OWNER").andExpect(status().isBadRequest());
        mvc.perform(delete("/api/v1/workspaces/{id}/members/not-an-id", admin.workspaceId()).with(admin))
                .andExpect(status().isBadRequest());
        assertThat(roleOf(member)).containsExactly("MEMBER");
    }

    private ResultActions list(TestTenant caller) throws Exception {
        return mvc.perform(get("/api/v1/workspaces/{id}/members", caller.workspaceId()).with(caller));
    }

    private ResultActions changeRole(TestTenant caller, TestTenant target, String role) throws Exception {
        return mvc.perform(patch(path(caller, target.userId())).with(caller).contentType(MediaType.APPLICATION_JSON)
                .content("{\"role\":\"%s\"}".formatted(role)));
    }

    private ResultActions remove(TestTenant caller, TestTenant target) throws Exception {
        return mvc.perform(delete(path(caller, target.userId())).with(caller));
    }

    private static String path(TestTenant caller, UUID userId) {
        return "/api/v1/workspaces/" + caller.workspaceId() + "/members/" + userId;
    }

    private ResultActions createLink(TestTenant caller) throws Exception {
        return mvc.perform(post("/api/v1/links").with(caller).contentType(MediaType.APPLICATION_JSON)
                .content("{\"originalUrl\":\"https://example.com\"}"));
    }

    private TestTenant colleagueWithOrgRole(String role) {
        TestTenant colleague = member.colleague(app, WorkspaceRole.VIEWER);
        jdbc.update("UPDATE org_members SET role = ? WHERE user_id = ?", role, colleague.userId());
        return colleague;
    }

    private TestTenant colleagueInAnotherWorkspace() {
        TestTenant colleague = member.colleague(app, WorkspaceRole.MEMBER);
        jdbc.update("UPDATE memberships SET workspace_id = ? WHERE user_id = ?", addWorkspace("Clients"),
                colleague.userId());
        return colleague;
    }

    private UUID addWorkspace(String name) {
        return jdbc.queryForObject("INSERT INTO workspaces (organization_id, name, slug) VALUES (?, ?, ?) RETURNING id",
                UUID.class, member.organizationId(), name, name.toLowerCase());
    }

    private void addToWorkspace(UUID workspaceId, TestTenant user) {
        jdbc.update("INSERT INTO memberships (workspace_id, user_id, role) VALUES (?, ?, 'MEMBER')",
                workspaceId, user.userId());
    }

    private void name(TestTenant user, String name) {
        jdbc.update("UPDATE users SET name = ? WHERE id = ?", name, user.userId());
    }

    private String emailOf(TestTenant user) {
        return jdbc.queryForObject("SELECT email FROM users WHERE id = ?", String.class, user.userId());
    }

    /** What is stored, in whichever workspace. */
    private List<String> roleOf(TestTenant user) {
        return jdbc.queryForList("SELECT role FROM memberships WHERE user_id = ?", String.class, user.userId());
    }
}
