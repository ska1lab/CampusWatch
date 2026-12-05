package com.campuswatch.module.incident.controller.vo;

import java.util.UUID;

public record TaskIncidentSummaryVO(
        UUID incidentId,
        UUID campusId,
        String campusCode,
        String campusName,
        String locationSummary,
        String phase,
        String currentRisk,
        String primaryWarningTitle,
        String acceptedAt) {}
