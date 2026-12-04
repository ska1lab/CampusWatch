package com.campuswatch.module.confirmation.service;

import com.campuswatch.module.confirmation.controller.vo.ReviewedNoticeSnapshotVO;
import java.time.Instant;
import java.util.UUID;

/**
 * Locked confirmation + draft state handed off from assistance domain to target execution domains
 * (e.g. notice delivery) inside the caller's ACID transaction.
 */
public record ConfirmationExecutionContext(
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
        String audienceDigest,
        ReviewedNoticeSnapshotVO reviewedSnapshot,
        Instant confirmedAt) {}
