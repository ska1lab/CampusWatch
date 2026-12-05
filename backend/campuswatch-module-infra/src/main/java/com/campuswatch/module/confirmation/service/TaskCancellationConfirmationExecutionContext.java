package com.campuswatch.module.confirmation.service;

import com.campuswatch.module.confirmation.controller.vo.ReviewedTaskCancellationSnapshotVO;
import java.time.Instant;
import java.util.UUID;

public record TaskCancellationConfirmationExecutionContext(
        UUID confirmationId,
        UUID actorId,
        String actionType,
        UUID targetTaskId,
        long expectedTaskVersion,
        UUID draftId,
        int confirmedRevisionNo,
        int currentDraftRevisionNo,
        String draftStatus,
        String reviewedDigest,
        ReviewedTaskCancellationSnapshotVO snapshot,
        Instant confirmedAt) {}
