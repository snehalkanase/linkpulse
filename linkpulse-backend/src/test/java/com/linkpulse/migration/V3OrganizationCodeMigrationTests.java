package com.linkpulse.migration;

import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs V1–V2 on a fresh database, inserts codes the old code allowed, then applies V3. */
class V3OrganizationCodeMigrationTests extends MigrationTestSupport {

    @Test
    void upperCasesAndTrimsExistingCodes() {
        migrateTo("2");
        db.update("INSERT INTO organizations (name, code) VALUES ('A', 'acme'), ('B', ' Beta '), ('C', 'GAMMA')");

        migrateTo("3");

        assertThat(db.queryForList("SELECT code FROM organizations ORDER BY code", String.class))
                .containsExactly("ACME", "BETA", "GAMMA");
    }

    @Test
    void stopsWithAClearMessageWhenCodesDifferOnlyByCase() {
        migrateTo("2");
        db.update("INSERT INTO organizations (name, code) VALUES ('A', 'acme'), ('B', 'ACME')");

        assertThatThrownBy(() -> migrateTo("3"))
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("differ only by case")
                .hasMessageContaining("ACME");
    }
}
