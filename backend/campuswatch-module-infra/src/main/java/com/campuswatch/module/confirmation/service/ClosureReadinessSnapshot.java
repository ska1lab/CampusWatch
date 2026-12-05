package com.campuswatch.module.confirmation.service;

import java.util.List;
import java.util.UUID;

/**
 * Read-only closure readiness evaluation for an incident used by {@link ActionDraftService} when
 * confirming or inspecting {@code CLOSE_INCIDENT} drafts.
 */
public record ClosureReadinessSnapshot(
        UUID incidentId,
        UUID campusId,
        String phase,
        long version,
        boolean canCloseNormal,
        boolean canCloseZeroTask,
        List<String> normalBlockingReasons,
        List<String> zeroTaskBlockingReasons) {}
