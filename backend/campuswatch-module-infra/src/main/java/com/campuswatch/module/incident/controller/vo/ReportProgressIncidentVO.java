package com.campuswatch.module.incident.controller.vo;

import java.util.UUID;

public record ReportProgressIncidentVO(
        UUID incidentId,
        UUID campusId,
        String campusName,
        String phase,
        String currentRisk,
        boolean riskDecided,
        String acceptedAt,
        String primaryWarningTitle) {}
