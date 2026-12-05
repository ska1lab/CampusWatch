package com.campuswatch.module.incident.controller.vo;

import java.util.UUID;

public record IncidentRequirementVO(
        UUID requirementId,
        UUID incidentId,
        String description,
        boolean required,
        boolean waived,
        String waivedAt,
        String waiverReason,
        UUID waivedBy,
        String waivedByName,
        UUID waiverConfirmationId,
        UUID activeTaskId,
        String activeTaskStatus,
        UUID acceptedTaskId) {}
