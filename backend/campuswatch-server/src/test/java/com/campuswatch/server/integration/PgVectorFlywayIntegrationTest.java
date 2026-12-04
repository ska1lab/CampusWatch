package com.campuswatch.server.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class PgVectorFlywayIntegrationTest extends AbstractPostgresIntegrationTest {

    @Test
    void flywayV1InstallsVectorAndUuidExtensionsAndPgVectorStoreInitializes() {
        assertFlywayMigrationApplied("1");
        assertExtensionInstalled("vector");
        assertExtensionInstalled("uuid-ossp");

        String generatedUuid = jdbcTemplate.queryForObject("SELECT uuid_generate_v4()::text", String.class);
        assertThat(UUID.fromString(generatedUuid)).isNotNull();

        Double cosineDistance =
                jdbcTemplate.queryForObject(
                        "SELECT ('[1,0,0]'::vector(3) <=> '[0,1,0]'::vector(3))::double precision",
                        Double.class);
        assertThat(cosineDistance).isCloseTo(1.0, within(1e-6));

        Integer vectorStoreTables =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM information_schema.tables "
                                + "WHERE table_schema = 'public' AND table_name = 'vector_store'",
                        Integer.class);
        assertThat(vectorStoreTables).isEqualTo(1);

        assertThat(databaseHealthProbe.isUp()).isTrue();
    }
}
