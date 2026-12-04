package com.campuswatch.module.incident.controller.vo;

import java.util.UUID;

public record ReportProgressResponse(
        UUID reportId,
        UUID occurredCampusId,
        String occurredCampusName,
        String location,
        String submittedAt,
        String reviewStatus,
        String reviewReason,
        String reviewedAt,
        long supplementCount,
        long attachmentCount,
        String statusSummary,
        ReportProgressIncidentVO linkedIncident) {}
