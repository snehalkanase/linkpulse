package com.linkpulse.migration;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs V1–V4 on a fresh database, inserts users with the old single role, then applies V5. */
class V5MembershipsMigrationTests extends MigrationTestSupport {

    @Test
    void existingUsersKeepAccessToTheirOwnOrganizationOnly() {
        migrateTo("3");
        UUID acme = insertOrganization("ACME");
        UUID beta = insertOrganization("BETA");
        insertUser(acme, "admin@acme.test", "ADMIN");
        insertUser(acme, "user@acme.test", "USER");
        insertUser(beta, "admin@beta.test", "ADMIN");

        migrateTo("5");

        assertThat(db.queryForList("""
                SELECT u.email || ' ' || o.code || ' ' || m.role
                  FROM org_members m
                  JOIN users u ON u.id = m.user_id
                  JOIN organizations o ON o.id = m.organization_id""", String.class))
                .containsExactlyInAnyOrder("admin@acme.test ACME OWNER", "user@acme.test ACME MEMBER",
                        "admin@beta.test BETA OWNER");
        assertThat(db.queryForList("""
                SELECT u.email || ' ' || o.code || '/' || w.slug || ' ' || m.role
                  FROM memberships m
                  JOIN users u ON u.id = m.user_id
                  JOIN workspaces w ON w.id = m.workspace_id
                  JOIN organizations o ON o.id = w.organization_id""", String.class))
                .containsExactlyInAnyOrder("admin@acme.test ACME/default ADMIN", "user@acme.test ACME/default MEMBER",
                        "admin@beta.test BETA/default ADMIN");
    }

    @Test
    void aUserHasOneRolePerOrganizationAndPerWorkspace() {
        migrateTo("5");
        UUID org = insertOrganization("ACME");
        UUID user = insertUser(org, "a@acme.test", "USER");
        UUID workspace = insertWorkspace(org);
        insertOrgMember(org, user, "MEMBER");
        insertMembership(workspace, user, "MEMBER");

        assertThatThrownBy(() -> insertOrgMember(org, user, "ADMIN"))
                .isInstanceOf(DuplicateKeyException.class)
                .hasMessageContaining("uk_org_members_org_user");
        assertThatThrownBy(() -> insertMembership(workspace, user, "ADMIN"))
                .isInstanceOf(DuplicateKeyException.class)
                .hasMessageContaining("uk_memberships_workspace_user");
    }

    @Test
    void rolesOfTheOtherLevelAreRejected() {
        migrateTo("5");
        UUID org = insertOrganization("ACME");
        UUID user = insertUser(org, "a@acme.test", "USER");
        UUID workspace = insertWorkspace(org);

        assertThatThrownBy(() -> insertOrgMember(org, user, "VIEWER"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_org_members_role");
        assertThatThrownBy(() -> insertMembership(workspace, user, "OWNER"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_memberships_role");
    }

    private UUID insertOrganization(String code) {
        return db.queryForObject("INSERT INTO organizations (name, code) VALUES (?, ?) RETURNING id",
                UUID.class, code, code);
    }

    private UUID insertUser(UUID org, String email, String role) {
        return db.queryForObject("""
                INSERT INTO users (organization_id, name, email, password_hash, role)
                VALUES (?, ?, ?, 'x', ?) RETURNING id""", UUID.class, org, email, email, role);
    }

    private UUID insertWorkspace(UUID org) {
        return db.queryForObject("""
                INSERT INTO workspaces (organization_id, name, slug)
                VALUES (?, 'Default', 'default') RETURNING id""", UUID.class, org);
    }

    private void insertOrgMember(UUID org, UUID user, String role) {
        db.update("INSERT INTO org_members (organization_id, user_id, role) VALUES (?, ?, ?)", org, user, role);
    }

    private void insertMembership(UUID workspace, UUID user, String role) {
        db.update("INSERT INTO memberships (workspace_id, user_id, role) VALUES (?, ?, ?)", workspace, user, role);
    }
}
