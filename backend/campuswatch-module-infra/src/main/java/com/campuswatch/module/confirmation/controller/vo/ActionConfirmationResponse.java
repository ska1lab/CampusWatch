package com.campuswatch.module.confirmation.controller.vo;

import java.util.List;
import java.util.UUID;

public record ActionConfirmationResponse(
        UUID confirmationId,
        UUID actorId,
        String actionType,
        UUID targetRef,
        long expectedTargetVersion,
        UUID draftId,
        int revisionNo,
        String reviewedDigest,
        String audienceDigest,
        String confirmedAt,
        String status,
        List<String> staleReasons,
        ReviewedNoticeSnapshotVO reviewedSnapshot,
        CommandReceiptSummaryVO receipt) {}
