package com.linkpulse.migration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The invitations table (ADR-001). */
class V9InvitationsMigrationTests extends MigrationTestSupport {

    private static final String EMAIL = "new@acme.test";

    private UUID org;
    private UUID workspace;
    private UUID inviter;

    @BeforeEach
    void migrateAndAddAWorkspace() {
        migrateTo("9");
        org = db.queryForObject("INSERT INTO organizations (name) VALUES ('Acme') RETURNING id", UUID.class);
        workspace = addWorkspace("default");
        inviter = db.queryForObject("""
                INSERT INTO users (organization_id, name, email, password_hash, role)
                VALUES (?, 'Ann', 'ann@acme.test', 'x', 'ADMIN') RETURNING id""", UUID.class, org);
    }

    @Test
    void aNewInvitationIsNotAccepted() {
        UUID invitation = invite(workspace, EMAIL, "MEMBER", newHash());

        assertThat(db.queryForMap("SELECT * FROM invitations WHERE id = ?", invitation))
                .containsEntry("workspace_id", workspace)
                .containsEntry("email", EMAIL)
                .containsEntry("role", "MEMBER")
                .containsEntry("invited_by", inviter)
                .containsEntry("accepted_at", null)
                .doesNotContainEntry("created_at", null);
    }

    /** A stolen database must not contain usable tokens, so only a SHA-256 hash fits in the column. */
    @Test
    void anythingButAHashIsRejected() {
        for (String notAHash : List.of("q83vEjRWeJCrze8SNFZ4kKvN7xI0VniQq83vEjRWeJA", "A".repeat(64), "")) {
            assertThatThrownBy(() -> invite(workspace, EMAIL, "MEMBER", notAHash))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("chk_invitations_hash");
        }
    }

    @Test
    void aHashIsStoredOnlyOnce() {
        String hash = newHash();
        invite(workspace, EMAIL, "MEMBER", hash);

        assertThatThrownBy(() -> invite(workspace, "other@acme.test", "MEMBER", hash))
                .isInstanceOf(DuplicateKeyException.class)
                .hasMessageContaining("uk_invitations_hash");
    }

    /** Nobody is invited as OWNER: an invitation is for one workspace, not for the organization. */
    @Test
    void theRoleIsAWorkspaceRole() {
        for (String role : List.of("ADMIN", "MEMBER", "VIEWER")) {
            invite(workspace, role.toLowerCase() + "@acme.test", role, newHash());
        }
        for (String role : List.of("OWNER", "admin", "")) {
            assertThatThrownBy(() -> invite(workspace, EMAIL, role, newHash()))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("chk_invitations_role");
        }
    }

    /** Like users.email, or the invited person's account would not match. */
    @Test
    void emailsAreLowerCase() {
        assertThatThrownBy(() -> invite(workspace, "New@acme.test", "MEMBER", newHash()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_invitations_email_lower");
    }

    /** Otherwise an older link would still work after someone is invited again with a lower role. */
    @Test
    void aPersonHasOneOpenInvitationPerWorkspace() {
        UUID first = invite(workspace, EMAIL, "ADMIN", newHash());

        assertThatThrownBy(() -> invite(workspace, EMAIL, "VIEWER", newHash()))
                .isInstanceOf(DuplicateKeyException.class)
                .hasMessageContaining("uk_invitations_open");
        invite(addWorkspace("clients"), EMAIL, "VIEWER", newHash());

        // They accepted, were removed later, and are welcome again.
        db.update("UPDATE invitations SET accepted_at = now() WHERE id = ?", first);
        invite(workspace, EMAIL, "VIEWER", newHash());
    }

    @Test
    void everythingButTheInviterAndTheAcceptanceIsRequired() {
        invite(workspace, EMAIL, "MEMBER", newHash());

        for (String column : List.of("workspace_id", "email", "role", "token_hash", "expires_at", "created_at")) {
            assertThatThrownBy(() -> db.update("UPDATE invitations SET " + column + " = NULL"))
                    .as(column).isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("\"" + column + "\"");
        }
    }

    @Test
    void invitationsGoWithTheirWorkspaceButOutliveTheInviter() {
        UUID invitation = invite(workspace, EMAIL, "MEMBER", newHash());

        db.update("DELETE FROM users WHERE id = ?", inviter);
        assertThat(db.queryForMap("SELECT invited_by FROM invitations WHERE id = ?", invitation))
                .containsEntry("invited_by", null);

        db.update("DELETE FROM workspaces WHERE id = ?", workspace);
        assertThat(db.queryForObject("SELECT count(*) FROM invitations", Integer.class)).isZero();
    }

    /** Listing a workspace's invitations, and deleting a user. */
    @Test
    void lookupsOtherThanByHashAreIndexed() {
        List<String> indexes = db.queryForList(
                "SELECT indexdef FROM pg_indexes WHERE tablename = 'invitations'", String.class);

        for (String column : List.of("workspace_id", "invited_by")) {
            assertThat(indexes).as(column).anyMatch(index -> index.contains("(" + column + ")"));
        }
    }

    private UUID addWorkspace(String slug) {
        return db.queryForObject("INSERT INTO workspaces (organization_id, name, slug) VALUES (?, ?, ?) RETURNING id",
                UUID.class, org, slug, slug);
    }

    private UUID invite(UUID workspaceId, String email, String role, String hash) {
        return db.queryForObject("""
                INSERT INTO invitations (workspace_id, email, role, token_hash, invited_by, expires_at)
                VALUES (?, ?, ?, ?, ?, now() + interval '7 days') RETURNING id""",
                UUID.class, workspaceId, email, role, hash, inviter);
    }

    /** 64 lower-case hex digits, like a SHA-256 hash. */
    private static String newHash() {
        return (UUID.randomUUID() + "" + UUID.randomUUID()).replace("-", "");
    }
}
