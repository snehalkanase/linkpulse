package com.linkpulse.link.controller;

import com.jayway.jsonpath.JsonPath;
import com.linkpulse.TestTenant;
import com.linkpulse.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** BUG-09: anyone who knew a link's id could read, change and delete it. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LinkIsolationTests {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ApplicationContext app;

    @Autowired
    private JdbcTemplate jdbc;

    private TestTenant owner;
    private UUID linkId;

    @BeforeEach
    void createLink() throws Exception {
        owner = TestTenant.create(app);
        String link = mvc.perform(post("/api/v1/links").with(owner).param("orgId", owner.organizationId().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"originalUrl\":\"https://example.com\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        linkId = UUID.fromString(JsonPath.read(link, "$.id"));
    }

    @Test
    void theOwnerCanUseTheirLink() throws Exception {
        mvc.perform(getLink().with(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.originalUrl").value("https://example.com"));
        mvc.perform(update().with(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.originalUrl").value("https://evil.example"));
        mvc.perform(toggle().with(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.isActive").value(false));
        mvc.perform(deleteLink().with(owner)).andExpect(status().isNoContent());
        mvc.perform(getLink().with(owner)).andExpect(status().isNotFound());
    }

    @Test
    void anotherOrganizationCannotFindTheLink() throws Exception {
        expectNotFoundAndUnchanged(TestTenant.create(app));
    }

    /** The workspace is the boundary, not the organization (ADR-001): even an owner must select the right one. */
    @Test
    void theLinkIsNotFoundFromAnotherWorkspaceOfTheSameOrganization() throws Exception {
        jdbc.update("UPDATE org_members SET role = 'OWNER' WHERE user_id = ?", owner.userId());
        UUID otherWorkspace = jdbc.queryForObject(
                "INSERT INTO workspaces (organization_id, name, slug) VALUES (?, 'Clients', 'clients') RETURNING id",
                UUID.class, owner.organizationId());

        expectNotFoundAndUnchanged(owner.in(otherWorkspace));
    }

    @Test
    void namingAnotherOrganizationsWorkspaceDoesNotHelp() throws Exception {
        TestTenant stranger = TestTenant.create(app);

        for (MockHttpServletRequestBuilder request : everyRequest()) {
            mvc.perform(request.with(stranger.in(owner.workspaceId()))).andExpect(status().isForbidden());
        }
    }

    /** 404 and not 403, so that nobody can find out which ids exist. */
    private void expectNotFoundAndUnchanged(TestTenant caller) throws Exception {
        Map<String, Object> before = storedLink();

        for (MockHttpServletRequestBuilder request : everyRequest()) {
            mvc.perform(request.with(caller)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.detail").value("Link not found with id: " + linkId));
        }

        assertThat(storedLink()).isEqualTo(before);
    }

    private Map<String, Object> storedLink() {
        return jdbc.queryForMap("SELECT * FROM links WHERE id = ?", linkId);
    }

    private List<MockHttpServletRequestBuilder> everyRequest() {
        return List.of(getLink(), update(), toggle(), deleteLink());
    }

    private MockHttpServletRequestBuilder getLink() {
        return get("/api/v1/links/{id}", linkId);
    }

    private MockHttpServletRequestBuilder update() {
        return put("/api/v1/links/{id}", linkId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"originalUrl\":\"https://evil.example\"}");
    }

    private MockHttpServletRequestBuilder toggle() {
        return patch("/api/v1/links/{id}/toggle", linkId);
    }

    private MockHttpServletRequestBuilder deleteLink() {
        return delete("/api/v1/links/{id}", linkId);
    }
}
