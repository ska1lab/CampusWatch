package com.campuswatch.module.knowledge.service;

import java.util.Optional;
import java.util.UUID;

/**
 * Decoupled lookup port allowing the knowledge QA domain to inspect authorized incident/report
 * contexts without directly accessing incident DAL mappers.
 */
public interface QaContextLookupPort {

    Optional<IncidentContextSnapshot> findIncident(UUID incidentId);

    Optional<ReportContextSnapshot> findReport(UUID reportId);

    record IncidentContextSnapshot(
            UUID id, UUID campusId, String phase, String currentRisk) {}

    record ReportContextSnapshot(
            UUID id,
            UUID reporterId,
            UUID occurredCampusId,
            String location,
            String description) {}
}
