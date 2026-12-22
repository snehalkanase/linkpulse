package com.linkpulse.tenancy.service;

import com.linkpulse.TestcontainersConfiguration;
import com.linkpulse.tenancy.entity.Organization;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** V4 covers organizations that already existed; new ones get their workspace from the service. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DefaultWorkspaceTests {

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void newOrganizationGetsADefaultWorkspace() {
        Organization org = new Organization();
        org.setName("New org");
        org.setCode("WS" + UUID.randomUUID().toString().substring(0, 8));

        UUID orgId = organizationService.createOrganization(org).getId();

        assertThat(jdbc.queryForList(
                "SELECT name || ':' || slug FROM workspaces WHERE organization_id = ?", String.class, orgId))
                .containsExactly("Default:default");
    }
}
