package com.campuswatch.module.incident.controller.vo;

import java.util.UUID;

public record TaskSummaryVO(
        UUID taskId,
        UUID incidentId,
        UUID requirementId,
        UUID campusId,
        String campusCode,
        String campusName,
        String incidentLocationSummary,
        String incidentPhase,
        String incidentRisk,
        String title,
        String requirementDescription,
        boolean required,
        UUID currentAssigneeId,
        String currentAssigneeLogin,
        String currentAssigneeName,
        String status,
        String acceptanceCriteria,
        String sourceDraftItemId,
        UUID dispatchConfirmationId,
        String dispatchedAt,
        long version) {}
