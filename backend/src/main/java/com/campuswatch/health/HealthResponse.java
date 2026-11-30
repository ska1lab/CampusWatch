package com.campuswatch.health;

public record HealthResponse(
        String status,
        String service,
        String timestamp,
        String database) {}
