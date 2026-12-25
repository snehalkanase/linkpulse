package com.linkpulse.shared.exception;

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
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Every error comes back as application/problem+json with the right status code. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@WithMockUser
class ApiErrorHandlingTests {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private OrganizationService organizationService;

    private UUID orgId;

    @BeforeEach
    void createOrganization() {
        Organization org = new Organization();
        org.setName("Test Org");
        org.setCode("T" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        org.setPlanType("FREE");
        orgId = organizationService.createOrganization(org).getId();
    }

    @Test
    void unknownLinkIdReturns404() throws Exception {
        expectProblem(mvc.perform(get("/api/v1/links/{id}", UUID.randomUUID())), 404)
                .andExpect(jsonPath("$.detail", containsString("Link not found")));
    }

    @Test
    void malformedIdReturns400() throws Exception {
        expectProblem(mvc.perform(get("/api/v1/links/not-a-uuid")), 400);
    }

    @Test
    void malformedJsonReturns400() throws Exception {
        expectProblem(mvc.perform(post("/api/v1/links").param("orgId", orgId.toString())
                .contentType(MediaType.APPLICATION_JSON).content("{not json")), 400);
    }

    @Test
    void duplicateAliasReturns409() throws Exception {
        String alias = uniqueAlias();
        createLink(alias).andExpect(status().isCreated())
                .andExpect(jsonPath("$.shortUrl").value("http://localhost:8080/" + alias));

        expectProblem(createLink(alias), 409)
                .andExpect(jsonPath("$.detail", containsString(alias)));
    }

    @Test
    void databaseNotNullViolationReturns400() throws Exception {
        // No orgId: links.organization_id is NOT NULL, so the insert fails in Postgres.
        String body = "{\"originalUrl\":\"https://example.com\",\"customAlias\":\"" + uniqueAlias() + "\"}";
        expectProblem(mvc.perform(post("/api/v1/links")
                .contentType(MediaType.APPLICATION_JSON).content(body)), 400);
    }

    @Test
    void unknownShortCodeReturns404() throws Exception {
        expectProblem(mvc.perform(get("/{code}", "no-such-code-" + uniqueAlias())), 404);
    }

    @Test
    void activeShortCodeRedirects() throws Exception {
        String alias = uniqueAlias();
        createLink(alias).andExpect(status().isCreated());

        mvc.perform(get("/{code}", alias))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com"));
    }

    @Test
    void disabledShortCodeReturns410() throws Exception {
        String alias = uniqueAlias();
        String id = com.jayway.jsonpath.JsonPath.read(
                createLink(alias).andReturn().getResponse().getContentAsString(), "$.id");
        mvc.perform(patch("/api/v1/links/{id}/toggle", id)).andExpect(status().isOk());

        expectProblem(mvc.perform(get("/{code}", alias)), 410);
    }

    @Test
    void wrongLoginReturns401() throws Exception {
        String body = "{\"email\":\"nobody@example.com\",\"password\":\"wrong\"}";
        expectProblem(mvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON).content(body)), 401);
    }

    private ResultActions createLink(String alias) throws Exception {
        String body = "{\"originalUrl\":\"https://example.com\",\"customAlias\":\"" + alias + "\"}";
        return mvc.perform(post("/api/v1/links").param("orgId", orgId.toString())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static ResultActions expectProblem(ResultActions result, int status) throws Exception {
        return result
                .andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status));
    }

    private static String uniqueAlias() {
        return "t-" + UUID.randomUUID().toString().substring(0, 8);
    }
}
