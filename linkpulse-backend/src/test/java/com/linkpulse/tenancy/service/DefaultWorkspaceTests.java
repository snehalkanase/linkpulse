package com.linkpulse.tenancy.service;

import com.linkpulse.TestcontainersConfiguration;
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
        UUID orgId = organizationService.create("New org").getId();

        assertThat(jdbc.queryForList(
                "SELECT name || ':' || slug FROM workspaces WHERE organization_id = ?", String.class, orgId))
                .containsExactly("Default:default");
    }
}
