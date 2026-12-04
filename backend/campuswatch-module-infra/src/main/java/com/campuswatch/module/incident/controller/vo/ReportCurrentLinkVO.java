package com.campuswatch.module.incident.controller.vo;

import java.util.UUID;

public record ReportCurrentLinkVO(
        UUID linkId,
        UUID incidentId,
        UUID incidentCampusId,
        String incidentPhase,
        String currentRisk,
        String linkedAt,
        String reason) {}
