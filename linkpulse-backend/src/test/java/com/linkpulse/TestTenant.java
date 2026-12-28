package com.linkpulse;

import com.linkpulse.identity.dto.AuthDTOs.LoginRequest;
import com.linkpulse.identity.entity.Role;
import com.linkpulse.identity.entity.User;
import com.linkpulse.identity.repository.UserRepository;
import com.linkpulse.identity.service.AuthService;
import com.linkpulse.tenancy.entity.OrgRole;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.entity.WorkspaceRole;
import com.linkpulse.tenancy.repository.OrganizationRepository;
import com.linkpulse.tenancy.service.MembershipService;
import com.linkpulse.tenancy.service.OrganizationService;
import com.linkpulse.tenancy.service.WorkspaceService;
import org.springframework.context.ApplicationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;

/**
 * A new organization with one logged-in MEMBER, working in its default workspace. Send a request as
 * that person with {@code mvc.perform(get("/api/v1/links").with(tenant))}.
 */
public record TestTenant(UUID organizationId, UUID workspaceId, UUID userId, String accessToken)
        implements RequestPostProcessor {

    public static TestTenant create(ApplicationContext app) {
        Organization organization = app.getBean(OrganizationService.class).create("Test tenant");
        UUID workspaceId = app.getBean(WorkspaceService.class).defaultWorkspaceOf(organization.getId()).getId();
        return addMember(app, organization, workspaceId, WorkspaceRole.MEMBER);
    }

    /** Someone else in the same organization and its default workspace, with this workspace role. */
    public TestTenant colleague(ApplicationContext app, WorkspaceRole role) {
        Organization organization = app.getBean(OrganizationRepository.class).findById(organizationId).orElseThrow();
        return addMember(app, organization, workspaceId, role);
    }

    /** Not by signing up, because that creates an organization of their own. The password is "password1". */
    private static TestTenant addMember(ApplicationContext app, Organization organization, UUID workspaceId,
                                        WorkspaceRole role) {
        User user = new User();
        user.setOrganization(organization);
        user.setName("Tester");
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.setPasswordHash(app.getBean(PasswordEncoder.class).encode("password1"));
        user.setRole(Role.USER);
        user.setVerified(true);
        app.getBean(UserRepository.class).save(user);
        app.getBean(MembershipService.class).join(organization, user.getId(), OrgRole.MEMBER, role);

        LoginRequest login = LoginRequest.builder().email(user.getEmail()).password("password1").build();
        String accessToken = app.getBean(AuthService.class).login(login, null).response().getToken();
        return new TestTenant(organization.getId(), workspaceId, user.getId(), accessToken);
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
