package com.campuswatch.server.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.campuswatch.module.infra.dal.health.DatabaseHealthProbe;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Shared base class for PostgreSQL + Flyway + pgvector integration tests across S01–S10.
 */
@IntegrationTest
public abstract class AbstractPostgresIntegrationTest {

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @Autowired
    protected DataSource dataSource;

    @Autowired
    protected DatabaseHealthProbe databaseHealthProbe;

    protected void assertExtensionInstalled(String extensionName) {
        Integer count =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM pg_extension WHERE extname = ?",
                        Integer.class,
                        extensionName);
        assertThat(count).as("PostgreSQL extension '%s' should be installed", extensionName).isEqualTo(1);
    }

    protected void assertFlywayMigrationApplied(String version) {
        Boolean success =
                jdbcTemplate.queryForObject(
                        "SELECT success FROM flyway_schema_history WHERE version = ?",
                        Boolean.class,
                        version);
        assertThat(success).as("Flyway migration V%s should succeed", version).isTrue();
    }
}
