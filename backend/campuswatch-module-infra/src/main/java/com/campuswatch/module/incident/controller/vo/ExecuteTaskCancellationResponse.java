package com.campuswatch.module.incident.controller.vo;

import java.util.UUID;

public record ExecuteTaskCancellationResponse(
        boolean replayed,
        UUID receiptId,
        UUID confirmationId,
        String mode,
        long incidentVersion,
        String cancelledAt,
        TaskDetailResponse task,
        IncidentRequirementVO requirement) {}
