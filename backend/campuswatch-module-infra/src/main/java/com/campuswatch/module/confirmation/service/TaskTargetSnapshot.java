package com.campuswatch.module.confirmation.service;

import java.util.UUID;

/**
 * Read-only snapshot of a task and its owning incident/requirement used by {@link
 * ActionDraftService} to validate REASSIGN/REPLACE, CANCEL_TASK, and CANCEL_AND_WAIVE drafts and
 * confirmations.
 */
public record TaskTargetSnapshot(
        UUID taskId,
        UUID incidentId,
        UUID incidentCampusId,
        String incidentPhase,
        long incidentVersion,
        UUID requirementId,
        String requirementDescription,
        boolean required,
        boolean requirementWaived,
        String title,
        String status,
        UUID currentAssigneeId,
        long taskVersion) {}
