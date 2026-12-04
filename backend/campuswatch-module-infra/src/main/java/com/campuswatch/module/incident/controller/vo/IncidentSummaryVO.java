package com.campuswatch.module.incident.controller.vo;

import java.util.UUID;

public record IncidentSummaryVO(
        UUID incidentId,
        UUID campusId,
        String campusCode,
        String campusName,
        String locationSummary,
        String phase,
        String currentRisk,
        UUID primaryWarningId,
        String primaryWarningTitle,
        String acceptedAt,
        UUID acceptedBy,
        String acceptedByName,
        UUID intakeReportId,
        String firstReportedAt,
        long reportCount,
        long riskDecisionCount,
        long version) {}
