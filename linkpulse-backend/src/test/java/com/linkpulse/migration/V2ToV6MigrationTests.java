package com.linkpulse.migration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Upgrades a database from before workspaces existed (V2) to V6 in one go, the way a real
 * deployment would. The V3–V6 tests check each step; this one checks them together, on data
 * with the awkward cases the old code allowed.
 */
class V2ToV6MigrationTests extends MigrationTestSupport {

    private static final List<String> OLD_TABLES = List.of(
            "organizations", "users", "domains", "links", "link_clicks", "api_keys", "subscriptions");

    private Map<String, List<String>> before;

    @BeforeEach
    void upgradeOldDatabase() {
        migrateTo("2");
        db.execute("""
                INSERT INTO organizations (name, code, plan_type) VALUES
                    ('Acme', 'acme', 'PRO'),           -- mixed roles, code in lower case
                    ('Solo', ' Solo ', 'FREE'),        -- one admin, code with spaces
                    ('No admin', 'NOADMIN', 'FREE'),   -- nobody who could become owner
                    ('Empty', 'EMPTY', NULL);          -- created but never joined

                INSERT INTO users (organization_id, name, email, password_hash, role)
                SELECT o.id, u.name, u.email, 'x', u.role
                  FROM (VALUES ('Acme', 'Ann', 'ann@acme.test', 'ADMIN'),
                               ('Acme', 'Abe', 'abe@acme.test', 'ADMIN'),
                               ('Acme', 'Uma', 'uma@acme.test', 'USER'),
                               ('Solo', 'Sam', 'sam@solo.test', 'ADMIN'),
                               ('No admin', NULL, 'ned@noadmin.test', 'USER')) AS u (org, name, email, role)
                  JOIN organizations o ON o.name = u.org;

                INSERT INTO domains (organization_id, domain_name)
                SELECT id, 'go.acme.test' FROM organizations WHERE name = 'Acme';
                INSERT INTO api_keys (organization_id, api_key, name)
                SELECT id, 'test-key', 'CI' FROM organizations WHERE name = 'Acme';
                INSERT INTO subscriptions (organization_id, plan_name, status)
                SELECT id, 'PRO', 'ACTIVE' FROM organizations WHERE name = 'Acme';

                INSERT INTO links (organization_id, domain_id, created_by, original_url, short_url, is_active, expires_at)
                SELECT o.id, d.id, u.id, 'https://example.com/' || l.code, l.code, l.active, l.expires::timestamptz
                  FROM (VALUES ('Acme', 'go.acme.test', 'ann@acme.test', 'acme-domain', TRUE, NULL),
                               ('Acme', NULL, 'uma@acme.test', 'acme-expired', TRUE, '2025-01-01 00:00:00+00'),
                               ('Acme', NULL, NULL, 'acme-no-creator', FALSE, NULL),
                               -- the API let the client name any organization, so the creator can be from another one
                               ('Solo', NULL, 'uma@acme.test', 'solo-foreign-creator', TRUE, NULL),
                               ('No admin', NULL, 'ned@noadmin.test', 'noadmin-1', TRUE, NULL))
                       AS l (org, domain, creator, code, active, expires)
                  JOIN organizations o ON o.name = l.org
                  LEFT JOIN domains d ON d.domain_name = l.domain
                  LEFT JOIN users u ON u.email = l.creator;

                INSERT INTO link_clicks (link_id, ip_address, browser)
                SELECT l.id, '203.0.113.' || n, 'Chrome' FROM links l CROSS JOIN generate_series(1, 3) n;
                """);
        before = contents();

        migrateTo("6");
    }

    @Test
    void everyOrganizationHasExactlyOneDefaultWorkspace() {
        assertThat(db.queryForList("""
                SELECT o.code || ' ' || w.slug
                  FROM organizations o LEFT JOIN workspaces w ON w.organization_id = o.id""", String.class))
                .containsExactlyInAnyOrder("ACME default", "SOLO default", "NOADMIN default", "EMPTY default");
    }

    @Test
    void everyUserKeepsAccessWithTheMatchingRoles() {
        assertThat(db.queryForList("""
                SELECT concat_ws(' ', u.email, o.code, om.role, w.slug, m.role)
                  FROM users u
                  LEFT JOIN org_members om ON om.user_id = u.id
                  LEFT JOIN organizations o ON o.id = om.organization_id
                  LEFT JOIN memberships m ON m.user_id = u.id
                  LEFT JOIN workspaces w ON w.id = m.workspace_id AND w.organization_id = o.id""", String.class))
                .containsExactlyInAnyOrder(
                        "ann@acme.test ACME OWNER default ADMIN",
                        "abe@acme.test ACME OWNER default ADMIN",
                        "uma@acme.test ACME MEMBER default MEMBER",
                        "sam@solo.test SOLO OWNER default ADMIN",
                        "ned@noadmin.test NOADMIN MEMBER default MEMBER");
    }

    @Test
    void everyLinkIsInAWorkspaceOfItsOwnOrganization() {
        assertThat(db.queryForList("""
                SELECT concat_ws(' ', l.short_url, o.code, w.slug)
                  FROM links l
                  LEFT JOIN workspaces w ON w.id = l.workspace_id
                  LEFT JOIN organizations o ON o.id = w.organization_id""", String.class))
                .containsExactlyInAnyOrder(
                        "acme-domain ACME default",
                        "acme-expired ACME default",
                        "acme-no-creator ACME default",
                        "solo-foreign-creator SOLO default",
                        "noadmin-1 NOADMIN default");
    }

    @Test
    void nothingElseIsLostOrChanged() {
        assertThat(before).allSatisfy((table, rows) -> assertThat(rows).as(table).isNotEmpty());
        assertThat(contents()).isEqualTo(before);
    }

    /** Every row of the old tables, without the two columns the migrations change on purpose. */
    private Map<String, List<String>> contents() {
        Map<String, List<String>> contents = new LinkedHashMap<>();
        for (String table : OLD_TABLES) {
            String changed = switch (table) {
                case "organizations" -> "code";
                case "links" -> "workspace_id";
                default -> "";
            };
            contents.put(table, db.queryForList(
                    "SELECT (to_jsonb(t) - ?)::text FROM " + table + " t ORDER BY id", String.class, changed));
        }
        return contents;
    }
}
