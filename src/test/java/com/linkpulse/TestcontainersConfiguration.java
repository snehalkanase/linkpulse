package com.linkpulse;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Starts a real Postgres 18 in Docker for tests. @ServiceConnection points the
 * datasource at it, and Flyway applies the real migrations, so tests exercise
 * the same schema as production (uuid-ossp, TIMESTAMPTZ, constraints).
 * Spring caches the context, so the container is shared across test classes.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer<?> postgresContainer() {
        return new PostgreSQLContainer<>(DockerImageName.parse("postgres:18-alpine")
                .asCompatibleSubstituteFor("postgres"));
    }
}
