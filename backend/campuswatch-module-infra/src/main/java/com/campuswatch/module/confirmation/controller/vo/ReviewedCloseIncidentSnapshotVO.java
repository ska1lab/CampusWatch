package com.campuswatch.module.confirmation.controller.vo;

import java.util.UUID;

public record ReviewedCloseIncidentSnapshotVO(
        CloseIncidentDraftPayloadVO payload,
        UUID incidentId,
        UUID incidentCampusId,
        String incidentPhase,
        String currentRisk,
        long incidentVersion) {}
