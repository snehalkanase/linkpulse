package com.linkpulse.migration;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs V1–V5 on a fresh database, inserts links without a workspace, then applies V6. */
class V6LinkWorkspaceMigrationTests extends MigrationTestSupport {

    @Test
    void existingLinksMoveToTheDefaultWorkspaceOfTheirOwnOrganization() {
        migrateTo("5");
        UUID acme = insertOrganization("ACME");
        UUID beta = insertOrganization("BETA");
        insertWorkspace(acme, "client-a");
        insertWorkspace(acme, "default");
        insertWorkspace(beta, "default");
        insertLink(acme, "acme-1");
        insertLink(acme, "acme-2");
        insertLink(beta, "beta-1");

        migrateTo("6");

        assertThat(db.queryForList("""
                SELECT l.short_url || ' ' || o.code || '/' || w.slug
                  FROM links l
                  LEFT JOIN workspaces w ON w.id = l.workspace_id
                  LEFT JOIN organizations o ON o.id = w.organization_id
                 ORDER BY l.short_url""", String.class))
                .containsExactly("acme-1 ACME/default", "acme-2 ACME/default", "beta-1 BETA/default");
    }

    @Test
    void aLinkMustBelongToAnExistingWorkspace() {
        migrateTo("6");
        UUID acme = insertOrganization("ACME");

        assertThatThrownBy(() -> insertLink(acme, "no-workspace"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("workspace_id");
        assertThatThrownBy(() -> db.update("""
                INSERT INTO links (organization_id, workspace_id, original_url, short_url)
                VALUES (?, ?, 'https://example.com', 'unknown-workspace')""", acme, UUID.randomUUID()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_links_workspace");
    }

    @Test
    void listingAWorkspacesLinksNewestFirstIsIndexed() {
        migrateTo("6");

        assertThat(db.queryForList("SELECT indexdef FROM pg_indexes WHERE tablename = 'links'", String.class))
                .anyMatch(index -> index.endsWith("(workspace_id, created_at DESC)"));
    }

    private UUID insertOrganization(String code) {
        return db.queryForObject("INSERT INTO organizations (name, code) VALUES (?, ?) RETURNING id",
                UUID.class, code, code);
    }

    private void insertWorkspace(UUID org, String slug) {
        db.update("INSERT INTO workspaces (organization_id, name, slug) VALUES (?, ?, ?)", org, slug, slug);
    }

    private void insertLink(UUID org, String shortUrl) {
        db.update("INSERT INTO links (organization_id, original_url, short_url) VALUES (?, 'https://example.com', ?)",
                org, shortUrl);
    }
}
