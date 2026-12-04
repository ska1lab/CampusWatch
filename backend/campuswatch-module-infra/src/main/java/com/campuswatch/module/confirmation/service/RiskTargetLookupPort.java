package com.campuswatch.module.confirmation.service;

import java.util.Optional;
import java.util.UUID;

/**
 * Outbound port implemented by the incident domain to look up target incidents for risk-level drafts.
 */
public interface RiskTargetLookupPort {

    Optional<RiskIncidentTargetSnapshot> findIncidentTarget(UUID incidentId);
}
