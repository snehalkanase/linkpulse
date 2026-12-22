package com.linkpulse.migration;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs V1–V3 on a fresh database, inserts organizations, then applies V4. */
class V4WorkspacesMigrationTests extends MigrationTestSupport {

    @Test
    void everyExistingOrganizationGetsOneDefaultWorkspace() {
        migrateTo("3");
        db.update("INSERT INTO organizations (name, code) VALUES ('Acme', 'ACME'), ('Beta', 'BETA')");

        migrateTo("4");

        assertThat(db.queryForList("""
                SELECT o.code || ':' || w.name || ':' || w.slug
                  FROM organizations o LEFT JOIN workspaces w ON w.organization_id = o.id
                 ORDER BY o.code""", String.class))
                .containsExactly("ACME:Default:default", "BETA:Default:default");
    }

    @Test
    void slugIsUniqueWithinAnOrganizationButReusableAcrossOrganizations() {
        migrateTo("4");
        UUID acme = insertOrganization("ACME");
        UUID beta = insertOrganization("BETA");
        insertWorkspace(acme, "client-a");
        insertWorkspace(beta, "client-a");

        assertThatThrownBy(() -> insertWorkspace(acme, "client-a"))
                .isInstanceOf(DuplicateKeyException.class)
                .hasMessageContaining("uk_workspaces_org_slug");
    }

    private UUID insertOrganization(String code) {
        return db.queryForObject("INSERT INTO organizations (name, code) VALUES (?, ?) RETURNING id",
                UUID.class, code, code);
    }

    private void insertWorkspace(UUID organizationId, String slug) {
        db.update("INSERT INTO workspaces (organization_id, name, slug) VALUES (?, ?, ?)",
                organizationId, slug, slug);
    }
}
