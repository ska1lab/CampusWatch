package com.campuswatch.health;

import java.time.Clock;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class HealthService {

    static final String SERVICE_NAME = "campuswatch-backend";

    private final DatabaseHealthProbe databaseHealthProbe;
    private final Clock clock;

    @Autowired
    public HealthService(DatabaseHealthProbe databaseHealthProbe) {
        this(databaseHealthProbe, Clock.systemUTC());
    }

    HealthService(DatabaseHealthProbe databaseHealthProbe, Clock clock) {
        this.databaseHealthProbe = databaseHealthProbe;
        this.clock = clock;
    }

    public HealthResponse check() {
        boolean dbUp = databaseHealthProbe.isUp();
        return new HealthResponse(
                dbUp ? "UP" : "DEGRADED",
                SERVICE_NAME,
                Instant.now(clock).toString(),
                dbUp ? "UP" : "DOWN");
    }
}
