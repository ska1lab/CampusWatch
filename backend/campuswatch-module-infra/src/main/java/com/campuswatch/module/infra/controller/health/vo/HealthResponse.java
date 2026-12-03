package com.campuswatch.module.infra.controller.health.vo;

public record HealthResponse(
        String status,
        String service,
        String timestamp,
        String database) {}
