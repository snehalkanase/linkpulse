package com.linkpulse.migration;

import com.linkpulse.TestcontainersConfiguration;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs V1–V2 on a fresh database, inserts codes the old code allowed, then applies V3. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class V3OrganizationCodeMigrationTests {

    @Autowired
    private DataSource appDataSource;

    private JdbcTemplate server;
    private String dbName;
    private DriverManagerDataSource scratch;

    @BeforeEach
    void createScratchDatabase() throws Exception {
        server = new JdbcTemplate(appDataSource);
        dbName = "v3test_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        server.execute("CREATE DATABASE " + dbName);

        try (Connection c = appDataSource.getConnection()) {
            String url = c.getMetaData().getURL();
            String base = url.substring(0, url.lastIndexOf('/') + 1);
            String query = url.contains("?") ? url.substring(url.indexOf('?')) : "";
            scratch = new DriverManagerDataSource(base + dbName + query, c.getMetaData().getUserName(),
                    appDataSource.unwrap(HikariDataSource.class).getPassword());
        }
    }

    @AfterEach
    void dropScratchDatabase() {
        server.execute("DROP DATABASE IF EXISTS " + dbName + " WITH (FORCE)");
    }

    @Test
    void upperCasesAndTrimsExistingCodes() {
        migrate("2");
        JdbcTemplate db = new JdbcTemplate(scratch);
        db.update("INSERT INTO organizations (name, code) VALUES ('A', 'acme'), ('B', ' Beta '), ('C', 'GAMMA')");

        migrate(null);

        assertThat(db.queryForList("SELECT code FROM organizations ORDER BY code", String.class))
                .containsExactly("ACME", "BETA", "GAMMA");
    }

    @Test
    void stopsWithAClearMessageWhenCodesDifferOnlyByCase() {
        migrate("2");
        new JdbcTemplate(scratch).update("INSERT INTO organizations (name, code) VALUES ('A', 'acme'), ('B', 'ACME')");

        assertThatThrownBy(() -> migrate(null))
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("differ only by case")
                .hasMessageContaining("ACME");
    }

    private void migrate(String target) {
        var config = Flyway.configure().dataSource(scratch).locations("classpath:db/migration");
        if (target != null) {
            config.target(target);
        }
        config.load().migrate();
    }
}
