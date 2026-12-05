package com.campuswatch.module.incident.controller.vo;

import java.util.List;
import java.util.UUID;

public record TaskDetailResponse(
        UUID taskId,
        UUID incidentId,
        UUID requirementId,
        UUID campusId,
        String campusCode,
        String campusName,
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
        UUID dispatchedBy,
        String dispatchedByName,
        String dispatchedAt,
        long version,
        TaskIncidentSummaryVO incidentSummary,
        List<ReportAttachmentVO> attachments,
        List<TaskBasisCitationVO> basisCitations) {}
