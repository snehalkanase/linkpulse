package com.linkpulse.shared.config;

import com.linkpulse.link.controller.LinkController;
import com.linkpulse.link.service.LinkService;
import com.linkpulse.shared.exception.GlobalExceptionHandler;
import com.linkpulse.tenancy.controller.OrganizationController;
import com.linkpulse.tenancy.controller.TenantContextDocs;
import com.linkpulse.tenancy.controller.TenantContextResolver;
import com.linkpulse.tenancy.controller.WorkspaceController;
import com.linkpulse.tenancy.service.MembershipService;
import com.linkpulse.tenancy.service.OrganizationService;
import com.linkpulse.tenancy.service.WorkspaceService;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.mail.MailSenderAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BUG-27: Swagger UI and the OpenAPI description exist in the dev profile only. No database needed.
 *
 * <p>MockMvc is a method parameter, because a field here would belong to an app without either profile.
 */
@SpringBootTest(classes = ApiDocsTests.App.class)
@AutoConfigureMockMvc
class ApiDocsTests {

    /** Deliberately without @Configuration: the main app would find it and lose its database too. */
    @EnableAutoConfiguration(exclude = {
            DataSourceAutoConfiguration.class, HibernateJpaAutoConfiguration.class, FlywayAutoConfiguration.class,
            MailSenderAutoConfiguration.class})
    @Import({SecurityConfig.class, GlobalExceptionHandler.class, LinkController.class, OrganizationController.class,
            WorkspaceController.class,
            TenantContextResolver.class, TenantContextDocs.class})
    static class App {
    }

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private MembershipService membershipService;

    @MockitoBean
    private LinkService linkService;

    @MockitoBean
    private OrganizationService organizationService;

    @MockitoBean
    private WorkspaceService workspaceService;

    @Nested
    @ActiveProfiles("dev")
    class InDev {

        @Test
        void docsAreOpen(@Autowired MockMvc mvc) throws Exception {
            mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andExpect(jsonPath("$.openapi").exists());
            mvc.perform(get("/v3/api-docs/swagger-config")).andExpect(status().isOk());
            mvc.perform(get("/swagger-ui.html")).andExpect(status().isFound());
            mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
        }

        /** The frontend's types are generated from the docs. */
        @Test
        void docsAskForTheWorkspaceHeaderInsteadOfATenant(@Autowired MockMvc mvc) throws Exception {
            String getLink = "$.paths['/api/v1/links/{id}'].get.parameters";
            mvc.perform(get("/v3/api-docs"))
                    .andExpect(jsonPath(getLink + "[*].name", containsInAnyOrder("id", "X-Workspace-Id")))
                    .andExpect(jsonPath(getLink + "[?(@.in == 'header' && @.required == true)].name",
                            contains("X-Workspace-Id")))
                    .andExpect(jsonPath("$.components.schemas.TenantContext").doesNotExist());
        }

        @Test
        void docsDoNotAskForTheOrganizationThatComesFromTheLogin(@Autowired MockMvc mvc) throws Exception {
            mvc.perform(get("/v3/api-docs"))
                    .andExpect(jsonPath("$.paths['/api/v1/orgs/current'].patch.requestBody").exists())
                    .andExpect(jsonPath("$.paths['/api/v1/orgs/current'].patch.parameters").doesNotExist())
                    .andExpect(jsonPath("$.components.schemas.OrgContext").doesNotExist());
        }

        @Test
        void docsAskForTheWorkspaceInThePathWhereThereIsOne(@Autowired MockMvc mvc) throws Exception {
            String deleteWorkspace = "$.paths['/api/v1/workspaces/{workspaceId}'].delete.parameters";
            mvc.perform(get("/v3/api-docs"))
                    .andExpect(jsonPath(deleteWorkspace + "[*].name", containsInAnyOrder("workspaceId", "force")))
                    .andExpect(jsonPath(deleteWorkspace + "[?(@.in == 'path' && @.required == true)].name",
                            contains("workspaceId")));
        }
    }

    @Nested
    @ActiveProfiles("prod")
    class InProd {

        /** Not even for someone who is logged in. */
        @ParameterizedTest
        @ValueSource(strings = {"/v3/api-docs", "/v3/api-docs.yaml", "/v3/api-docs/swagger-config",
                "/swagger-ui.html", "/swagger-ui/index.html"})
        void docsDoNotExist(String path, @Autowired MockMvc mvc) throws Exception {
            mvc.perform(get(path).with(jwt())).andExpect(status().isNotFound());
        }
    }
}
