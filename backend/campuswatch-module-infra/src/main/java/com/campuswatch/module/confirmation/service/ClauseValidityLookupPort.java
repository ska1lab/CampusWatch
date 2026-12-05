package com.campuswatch.module.confirmation.service;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Port for snapshotting and live-validating knowledge clause versions cited by action drafts.
 */
public interface ClauseValidityLookupPort {

    record ClauseValiditySnapshot(
            UUID clauseVersionId,
            UUID clauseId,
            UUID versionId,
            long currentMaterialRevision,
            String versionStatus,
            String indexStatus,
            Instant validFrom,
            Instant validUntil,
            Instant withdrawnAt,
            String locator,
            String edition,
            String sourceTitle) {

        public boolean isActiveAt(Instant now) {
            if (!"ACTIVE".equals(versionStatus) || !"READY".equals(indexStatus)) {
                return false;
            }
            if (withdrawnAt != null) {
                return false;
            }
            if (validFrom != null && validFrom.isAfter(now)) {
                return false;
            }
            return validUntil == null || validUntil.isAfter(now);
        }

        public String resolveInvalidReason(long recordedMaterialRevision, Instant now) {
            if (withdrawnAt != null || "WITHDRAWN".equals(versionStatus)) {
                return "CLAUSE_WITHDRAWN";
            }
            if (!"ACTIVE".equals(versionStatus)) {
                return "VERSION_NOT_ACTIVE";
            }
            if (!"READY".equals(indexStatus)) {
                return "INDEX_NOT_READY";
            }
            if (validFrom != null && validFrom.isAfter(now)) {
                return "NOT_YET_EFFECTIVE";
            }
            if (validUntil != null && !validUntil.isAfter(now)) {
                return "CLAUSE_EXPIRED";
            }
            if (currentMaterialRevision != recordedMaterialRevision) {
                return "MATERIAL_REVISION_CHANGED";
            }
            return null;
        }
    }

    Optional<ClauseValiditySnapshot> findClauseVersion(UUID clauseVersionId);
}
