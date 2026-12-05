package com.campuswatch.module.confirmation.service;

import com.campuswatch.module.confirmation.controller.vo.ReviewedCloseIncidentSnapshotVO;
import java.time.Instant;
import java.util.UUID;

public record CloseIncidentConfirmationExecutionContext(
        UUID confirmationId,
        UUID actorId,
        String actionType,
        UUID targetIncidentId,
        long expectedIncidentVersion,
        UUID draftId,
        int confirmedRevisionNo,
        int currentDraftRevisionNo,
        String draftStatus,
        String reviewedDigest,
        ReviewedCloseIncidentSnapshotVO snapshot,
        Instant confirmedAt) {}
