package com.campuswatch.module.incident.controller.vo;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record CorrectReportLinkRequest(
        @NotNull @Min(1) Long expectedReportVersion,
        @NotNull UUID expectedCurrentIncidentId,
        @NotBlank String targetKind,
        UUID targetIncidentId,
        UUID targetCampusId,
        Long expectedTargetIncidentVersion,
        @NotBlank @Size(max = 1000) String reason) {}
