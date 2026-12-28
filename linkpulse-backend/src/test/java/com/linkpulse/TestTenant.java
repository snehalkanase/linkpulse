package com.linkpulse;

import com.linkpulse.identity.dto.AuthDTOs.AuthResponse;
import com.linkpulse.identity.dto.AuthDTOs.RegisterRequest;
import com.linkpulse.identity.service.AuthService;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.entity.WorkspaceRole;
import com.linkpulse.tenancy.service.OrganizationService;
import com.linkpulse.tenancy.service.WorkspaceService;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;

/**
 * A new organization with one logged-in MEMBER, working in its default workspace. Send a request as
 * that person with {@code mvc.perform(get("/api/v1/links").with(tenant))}.
 */
public record TestTenant(UUID organizationId, UUID workspaceId, UUID userId, String accessToken)
        implements RequestPostProcessor {

    public static TestTenant create(ApplicationContext app) {
        Organization org = new Organization();
        org.setName("Test tenant");
        org.setCode("TT" + UUID.randomUUID().toString().substring(0, 13));
        UUID organizationId = app.getBean(OrganizationService.class).createOrganization(org).getId();

        UUID workspaceId = app.getBean(WorkspaceService.class).defaultWorkspaceOf(organizationId).getId();
        return register(app, org.getCode(), organizationId, workspaceId);
    }

    /** Someone else in the same workspace, with this workspace role. */
    public TestTenant colleague(ApplicationContext app, WorkspaceRole role) {
        JdbcTemplate jdbc = app.getBean(JdbcTemplate.class);
        String code = jdbc.queryForObject("SELECT code FROM organizations WHERE id = ?", String.class, organizationId);
        TestTenant colleague = register(app, code, organizationId, workspaceId);
        jdbc.update("UPDATE memberships SET role = ? WHERE workspace_id = ? AND user_id = ?",
                role.name(), workspaceId, colleague.userId);
        return colleague;
    }

    private static TestTenant register(ApplicationContext app, String code, UUID organizationId, UUID workspaceId) {
        AuthResponse member = app.getBean(AuthService.class).register(RegisterRequest.builder()
                .email(UUID.randomUUID() + "@example.com").password("password1").name("Tester")
                .organizationCode(code).build(), null).response();
        return new TestTenant(organizationId, workspaceId, member.getUserId(), member.getToken());
    }

    /** The same person, with another workspace selected. */
    public TestTenant in(UUID otherWorkspaceId) {
        return new TestTenant(organizationId, otherWorkspaceId, userId, accessToken);
    }

    @Override
    public MockHttpServletRequest postProcessRequest(MockHttpServletRequest request) {
        request.addHeader("Authorization", "Bearer " + accessToken);
        request.addHeader("X-Workspace-Id", workspaceId);
        return request;
    }
}
