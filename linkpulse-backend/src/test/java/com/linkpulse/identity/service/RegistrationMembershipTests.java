package com.linkpulse.identity.service;

import com.linkpulse.TestcontainersConfiguration;
import com.linkpulse.identity.dto.AuthDTOs.RegisterRequest;
import com.linkpulse.identity.entity.Role;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.service.OrganizationService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** V5 covers users who already existed; new ones get the same rows when they register. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class RegistrationMembershipTests {

    @Autowired
    private AuthService authService;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private JdbcTemplate jdbc;

    @ParameterizedTest
    @CsvSource({"ADMIN, OWNER, ADMIN", "USER, MEMBER, MEMBER"})
    void newUserJoinsTheOrganizationAndItsDefaultWorkspace(Role role, String orgRole, String workspaceRole) {
        Organization org = new Organization();
        org.setName("Join me");
        org.setCode("RM" + UUID.randomUUID().toString().substring(0, 8));
        organizationService.createOrganization(org);

        UUID userId = authService.register(RegisterRequest.builder()
                .email(UUID.randomUUID() + "@example.com").password("password1").name("New")
                .organizationCode(org.getCode()).role(role).build()).getUserId();

        assertThat(jdbc.queryForList("SELECT role FROM org_members WHERE user_id = ? AND organization_id = ?",
                String.class, userId, org.getId())).containsExactly(orgRole);
        assertThat(jdbc.queryForList("""
                SELECT m.role FROM memberships m JOIN workspaces w ON w.id = m.workspace_id
                 WHERE m.user_id = ? AND w.organization_id = ? AND w.slug = 'default'""",
                String.class, userId, org.getId())).containsExactly(workspaceRole);
    }
}
