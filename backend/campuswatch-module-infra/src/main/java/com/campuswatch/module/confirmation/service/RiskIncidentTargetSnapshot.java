package com.campuswatch.module.confirmation.service;

import java.util.UUID;

/**
 * Read-only snapshot of an incident target required by {@link ActionDraftService} to authorize and
 * validate {@code SET_RISK_LEVEL} drafts and confirmations without coupling confirmation to incident DAL.
 */
public record RiskIncidentTargetSnapshot(
        UUID incidentId, UUID campusId, String phase, String currentRisk, long version) {}
