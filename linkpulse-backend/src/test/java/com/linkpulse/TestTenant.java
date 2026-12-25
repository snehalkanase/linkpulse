package com.linkpulse;

import com.linkpulse.identity.dto.AuthDTOs.AuthResponse;
import com.linkpulse.identity.dto.AuthDTOs.RegisterRequest;
import com.linkpulse.identity.service.AuthService;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.service.OrganizationService;
import com.linkpulse.tenancy.service.WorkspaceService;
import org.springframework.context.ApplicationContext;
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

        AuthResponse member = app.getBean(AuthService.class).register(RegisterRequest.builder()
                .email(UUID.randomUUID() + "@example.com").password("password1").name("Tester")
                .organizationCode(org.getCode()).build(), null).response();

        UUID workspaceId = app.getBean(WorkspaceService.class).defaultWorkspaceOf(organizationId).getId();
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
