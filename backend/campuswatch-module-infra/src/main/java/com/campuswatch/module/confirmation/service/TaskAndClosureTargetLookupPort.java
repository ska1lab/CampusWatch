package com.campuswatch.module.confirmation.service;

import java.util.Optional;
import java.util.UUID;

/**
 * Outbound port implemented by the incident domain to inspect task and closure preconditions
 * without coupling confirmation to incident DAL.
 */
public interface TaskAndClosureTargetLookupPort {

    Optional<TaskTargetSnapshot> findTaskTarget(UUID taskId);

    Optional<ClosureReadinessSnapshot> evaluateClosureReadiness(UUID incidentId);
}
