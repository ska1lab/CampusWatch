package com.campuswatch.module.confirmation.controller.vo;

import java.util.UUID;

public record ReviewedRiskSnapshotVO(
        RiskDecisionDraftPayloadVO payload,
        UUID incidentId,
        UUID incidentCampusId,
        String incidentPhase,
        String previousRisk,
        long incidentVersion) {}
