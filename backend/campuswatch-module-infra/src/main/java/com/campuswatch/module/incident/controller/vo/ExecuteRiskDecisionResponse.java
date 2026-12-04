package com.campuswatch.module.incident.controller.vo;

import java.util.UUID;

public record ExecuteRiskDecisionResponse(
        boolean replayed,
        UUID receiptId,
        RiskDecisionVO decision,
        IncidentSummaryVO incident) {}
