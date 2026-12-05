package com.campuswatch.module.confirmation.service;

import com.campuswatch.module.confirmation.controller.vo.ReviewedTaskDispatchSnapshotVO;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record TaskDispatchConfirmationExecutionContext(
        UUID confirmationId,
        UUID actorId,
        String actionType,
        UUID targetIncidentId,
        long expectedTargetVersion,
        UUID draftId,
        int confirmedRevisionNo,
        int currentDraftRevisionNo,
        String draftStatus,
        String reviewedDigest,
        List<String> selectedItemIds,
        ReviewedTaskDispatchSnapshotVO snapshot,
        Instant confirmedAt) {}
