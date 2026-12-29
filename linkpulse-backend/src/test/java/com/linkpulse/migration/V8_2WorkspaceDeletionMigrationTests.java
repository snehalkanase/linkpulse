package com.linkpulse.migration;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class V8_2WorkspaceDeletionMigrationTests extends MigrationTestSupport {

    @Test
    void existingWorkspacesStayAndOnlyDeletedOnesFreeTheirSlug() {
        migrateTo("8.1");
        UUID org = db.queryForObject("INSERT INTO organizations (name) VALUES ('Acme') RETURNING id", UUID.class);
        addWorkspace(org);

        migrateTo("8.2");

        assertThat(db.queryForMap("SELECT slug, deleted_at FROM workspaces"))
                .containsEntry("slug", "default").containsEntry("deleted_at", null);
        assertThatThrownBy(() -> addWorkspace(org))
                .isInstanceOf(DuplicateKeyException.class).hasMessageContaining("uk_workspaces_org_slug");

        db.update("UPDATE workspaces SET deleted_at = now()");
        addWorkspace(org);
        db.update("UPDATE workspaces SET deleted_at = now()");
        assertThat(db.queryForObject("SELECT count(*) FROM workspaces", Long.class)).isEqualTo(2);
    }

    private void addWorkspace(UUID org) {
        db.update("INSERT INTO workspaces (organization_id, name, slug) VALUES (?, 'Default', 'default')", org);
    }
}
