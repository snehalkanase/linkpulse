package com.linkpulse.link.service;

import com.linkpulse.TestcontainersConfiguration;
import com.linkpulse.link.dto.CreateLinkRequest;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.service.OrganizationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** V6 covers links that already existed; new ones get their workspace when they are created. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class LinkWorkspaceTests {

    @Autowired
    private LinkService linkService;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void newLinkBelongsToTheDefaultWorkspaceOfItsOrganization() {
        Organization org = new Organization();
        org.setName("Links");
        org.setCode("LW" + UUID.randomUUID().toString().substring(0, 8));
        organizationService.createOrganization(org);

        UUID linkId = linkService.createLink(
                CreateLinkRequest.builder().originalUrl("https://example.com").build(), null, org.getId()).getId();

        assertThat(jdbc.queryForList("""
                SELECT w.slug FROM links l JOIN workspaces w ON w.id = l.workspace_id
                 WHERE l.id = ? AND w.organization_id = ?""", String.class, linkId, org.getId()))
                .containsExactly("default");
    }
}
