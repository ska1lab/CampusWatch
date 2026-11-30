package com.campuswatch.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class HealthServiceTest {

    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-11-30T15:00:00Z"), ZoneOffset.UTC);

    @Test
    void returnsUpWhenDatabaseIsReachable() {
        DatabaseHealthProbe probe = mock(DatabaseHealthProbe.class);
        when(probe.isUp()).thenReturn(true);

        HealthResponse response = new HealthService(probe, FIXED_CLOCK).check();

        assertThat(response.status()).isEqualTo("UP");
        assertThat(response.service()).isEqualTo("campuswatch-backend");
        assertThat(response.timestamp()).isEqualTo("2026-11-30T15:00:00Z");
        assertThat(response.database()).isEqualTo("UP");
    }

    @Test
    void returnsDegradedWhenDatabaseIsDown() {
        DatabaseHealthProbe probe = mock(DatabaseHealthProbe.class);
        when(probe.isUp()).thenReturn(false);

        HealthResponse response = new HealthService(probe, FIXED_CLOCK).check();

        assertThat(response.status()).isEqualTo("DEGRADED");
        assertThat(response.service()).isEqualTo("campuswatch-backend");
        assertThat(response.timestamp()).isEqualTo("2026-11-30T15:00:00Z");
        assertThat(response.database()).isEqualTo("DOWN");
    }
}
