package com.linkpulse.migration;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class V8_1OrganizationDeletionMigrationTests extends MigrationTestSupport {

    @Test
    void existingOrganizationsStayActiveAndKeepTheirCode() {
        migrateTo("8");
        db.update("INSERT INTO organizations (name, code) VALUES ('Acme', 'ACME')");

        migrateTo("8.1");

        assertThat(db.queryForMap("SELECT name, code, deleted_at FROM organizations"))
                .containsEntry("name", "Acme").containsEntry("code", "ACME").containsEntry("deleted_at", null);
    }

    /** Codes are no longer used to join, so new organizations have none. */
    @Test
    void newOrganizationsNeedNoCode() {
        migrateTo("8.1");

        db.update("INSERT INTO organizations (name) VALUES ('One'), ('Two')");

        assertThat(db.queryForObject("SELECT count(*) FROM organizations WHERE code IS NULL", Long.class)).isEqualTo(2);
        assertThatThrownBy(() -> db.update("INSERT INTO organizations (name, code) VALUES ('Lower', 'lower')"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_organizations_code_upper");
    }
}
