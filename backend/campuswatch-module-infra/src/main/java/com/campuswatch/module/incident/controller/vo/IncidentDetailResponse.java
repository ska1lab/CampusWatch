package com.campuswatch.module.incident.controller.vo;

import java.util.List;
import java.util.UUID;

public record IncidentDetailResponse(
        UUID incidentId,
        UUID campusId,
        String campusCode,
        String campusName,
        String locationSummary,
        String phase,
        String currentRisk,
        IncidentPrimaryWarningVO primaryWarning,
        String acceptedAt,
        UUID acceptedBy,
        String acceptedByName,
        UUID intakeReportId,
        String firstReportedAt,
        UUID predecessorId,
        String relationKind,
        long version,
        List<IncidentLinkedReportVO> linkedReports,
        List<RiskDecisionVO> riskDecisions) {}
