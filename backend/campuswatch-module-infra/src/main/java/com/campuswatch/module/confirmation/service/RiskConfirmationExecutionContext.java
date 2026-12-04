package com.campuswatch.module.confirmation.service;

import com.campuswatch.module.confirmation.controller.vo.ReviewedRiskSnapshotVO;
import java.time.Instant;
import java.util.UUID;

/**
 * Locked confirmation + draft state handed off from confirmation domain to the incident domain for
 * atomic risk decision execution.
 */
public record RiskConfirmationExecutionContext(
        UUID confirmationId,
        UUID actorId,
        String actionType,
        UUID targetRef,
        long expectedTargetVersion,
        UUID draftId,
        int confirmedRevisionNo,
        int currentDraftRevisionNo,
        String draftStatus,
        String reviewedDigest,
        ReviewedRiskSnapshotVO reviewedSnapshot,
        Instant confirmedAt) {}
