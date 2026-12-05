package com.campuswatch.module.confirmation.controller.vo;

import java.util.UUID;

public record ReviewedTaskCancellationSnapshotVO(
        UUID incidentId,
        UUID incidentCampusId,
        long incidentVersion,
        UUID taskId,
        long taskVersion,
        String taskTitle,
        String taskStatus,
        UUID requirementId,
        String requirementDescription,
        boolean required,
        String mode,
        String reason,
        String waiverReason) {}
