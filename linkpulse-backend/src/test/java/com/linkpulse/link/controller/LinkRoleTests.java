package com.linkpulse.link.controller;

import com.jayway.jsonpath.JsonPath;
import com.linkpulse.TestTenant;
import com.linkpulse.TestcontainersConfiguration;
import com.linkpulse.tenancy.entity.WorkspaceRole;
import com.linkpulse.tenancy.service.OrgContext;
import com.linkpulse.tenancy.service.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What each role may do with the links in its workspace: the role matrix of ADR-001. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LinkRoleTests {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ApplicationContext app;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping endpoints;

    /** A MEMBER, who created the link. */
    private TestTenant creator;
    private UUID linkId;

    @BeforeEach
    void createLink() throws Exception {
        creator = TestTenant.create(app);
        linkId = createLinkAs(creator);
    }

    @ParameterizedTest
    @EnumSource(WorkspaceRole.class)
    void everyRoleCanSeeAllLinksAndTheirStatistics(WorkspaceRole role) throws Exception {
        TestTenant colleague = creator.colleague(app, role);

        for (MockHttpServletRequestBuilder request : List.of(
                get("/api/v1/links/{id}", linkId),
                get("/api/v1/links/{id}/analytics", linkId),
                get("/api/v1/ai/links/{id}/summary", linkId))) {
            mvc.perform(request.with(colleague)).andExpect(status().isOk());
        }
        mvc.perform(get("/api/v1/links").with(colleague)).andExpect(jsonPath("$.totalItems").value(1));
    }

    @Test
    void viewerCannotCreateOrChangeLinks() throws Exception {
        TestTenant viewer = creator.colleague(app, WorkspaceRole.VIEWER);

        expectForbidden(mvc.perform(create().with(viewer)), "You don't have permission to do this.");
        expectCannotChangeLink(viewer, "You don't have permission to do this.");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM links WHERE workspace_id = ?",
                Long.class, creator.workspaceId())).isEqualTo(1);
    }

    /** The role is read from the database for each request, not from the token. */
    @Test
    void someoneMadeViewerCannotEvenChangeTheirOwnLinks() throws Exception {
        jdbc.update("UPDATE memberships SET role = 'VIEWER' WHERE user_id = ?", creator.userId());

        expectCannotChangeLink(creator, "You don't have permission to do this.");
    }

    @Test
    void memberCanCreateLinksAndChangeTheirOwn() throws Exception {
        TestTenant member = creator.colleague(app, WorkspaceRole.MEMBER);

        expectCanChangeLink(member, createLinkAs(member));
    }

    @Test
    void memberCannotChangeSomeoneElsesLink() throws Exception {
        expectCannotChangeLink(creator.colleague(app, WorkspaceRole.MEMBER), "You can only change links you created.");
    }

    @Test
    void workspaceAdminCanChangeEveryLink() throws Exception {
        TestTenant admin = creator.colleague(app, WorkspaceRole.ADMIN);

        createLinkAs(admin);
        expectCanChangeLink(admin, linkId);
    }

    @ParameterizedTest
    @ValueSource(strings = {"OWNER", "ADMIN"})
    void organizationOwnersAndAdminsCanChangeEveryLink(String orgRole) throws Exception {
        TestTenant manager = creator.colleague(app, WorkspaceRole.VIEWER);
        jdbc.update("UPDATE org_members SET role = ? WHERE user_id = ?", orgRole, manager.userId());

        expectCanChangeLink(manager, linkId);
    }

    /** Links from before logins existed have no creator. */
    @Test
    void onlyAdminsCanChangeALinkWithoutACreator() throws Exception {
        jdbc.update("UPDATE links SET created_by = NULL WHERE id = ?", linkId);

        expectCannotChangeLink(creator, "You can only change links you created.");
        expectCanChangeLink(creator.colleague(app, WorkspaceRole.ADMIN), linkId);
    }

    /** So that a new endpoint can't be added without deciding who may use it. */
    @Test
    void everyWorkspaceAndOrganizationEndpointSaysWhoMayUseIt() {
        List<HandlerMethod> workspaceEndpoints = endpoints.getHandlerMethods().values().stream()
                .filter(endpoint -> Arrays.stream(endpoint.getMethod().getParameterTypes())
                        .anyMatch(type -> type == TenantContext.class || type == OrgContext.class))
                .toList();

        assertThat(workspaceEndpoints).hasSizeGreaterThanOrEqualTo(16)
                .allSatisfy(endpoint -> assertThat(endpoint.hasMethodAnnotation(PreAuthorize.class))
                        .as("@PreAuthorize on " + endpoint).isTrue());
    }

    private UUID createLinkAs(TestTenant caller) throws Exception {
        String link = mvc.perform(create().with(caller)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(link, "$.id"));
    }

    private void expectCanChangeLink(TestTenant caller, UUID id) throws Exception {
        mvc.perform(update(id).with(caller)).andExpect(status().isOk());
        mvc.perform(toggle(id).with(caller)).andExpect(status().isOk());
        mvc.perform(delete("/api/v1/links/{id}", id).with(caller)).andExpect(status().isNoContent());
    }

    private void expectCannotChangeLink(TestTenant caller, String reason) throws Exception {
        Map<String, Object> before = jdbc.queryForMap("SELECT * FROM links WHERE id = ?", linkId);

        expectForbidden(mvc.perform(update(linkId).with(caller)), reason);
        expectForbidden(mvc.perform(toggle(linkId).with(caller)), reason);
        expectForbidden(mvc.perform(delete("/api/v1/links/{id}", linkId).with(caller)), reason);

        assertThat(jdbc.queryForMap("SELECT * FROM links WHERE id = ?", linkId)).isEqualTo(before);
    }

    private static void expectForbidden(ResultActions result, String reason) throws Exception {
        result.andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(reason));
    }

    private static MockHttpServletRequestBuilder create() {
        return post("/api/v1/links").contentType(MediaType.APPLICATION_JSON)
                .content("{\"originalUrl\":\"https://example.com\"}");
    }

    private static MockHttpServletRequestBuilder update(UUID id) {
        return put("/api/v1/links/{id}", id).contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Changed\"}");
    }

    private static MockHttpServletRequestBuilder toggle(UUID id) {
        return patch("/api/v1/links/{id}/toggle", id);
    }
}
