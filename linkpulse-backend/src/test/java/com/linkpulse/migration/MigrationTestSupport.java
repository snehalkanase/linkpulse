package com.linkpulse.migration;

import com.linkpulse.TestcontainersConfiguration;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.UUID;

/**
 * Gives each test its own empty database, so it can migrate to an old version, insert data
 * from that era, and then apply the migration under test.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
abstract class MigrationTestSupport {

    @Autowired
    private DataSource appDataSource;

    private JdbcTemplate server;
    private String dbName;
    private DriverManagerDataSource scratch;

    /** The scratch database. */
    protected JdbcTemplate db;

    @BeforeEach
    void createScratchDatabase() throws Exception {
        server = new JdbcTemplate(appDataSource);
        dbName = "migrationtest_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        server.execute("CREATE DATABASE " + dbName);

        try (Connection c = appDataSource.getConnection()) {
            String url = c.getMetaData().getURL();
            String base = url.substring(0, url.lastIndexOf('/') + 1);
            String query = url.contains("?") ? url.substring(url.indexOf('?')) : "";
            scratch = new DriverManagerDataSource(base + dbName + query, c.getMetaData().getUserName(),
                    appDataSource.unwrap(HikariDataSource.class).getPassword());
        }
        db = new JdbcTemplate(scratch);
    }

    @AfterEach
    void dropScratchDatabase() {
        server.execute("DROP DATABASE IF EXISTS " + dbName + " WITH (FORCE)");
    }

    protected void migrateTo(String version) {
        Flyway.configure().dataSource(scratch).locations("classpath:db/migration")
                .target(version).load().migrate();
    }

    /** All migrations plus the demo data, like the dev profile. */
    protected void migrateLikeDevProfile() {
        Flyway.configure().dataSource(scratch).locations("classpath:db/migration", "classpath:db/dev-data")
                .load().migrate();
    }
}
