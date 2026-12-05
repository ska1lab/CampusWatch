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
        Object reviewedSnapshot,
        CommandReceiptSummaryVO receipt,
        List<String> selectedItemIds) {

    public ActionConfirmationResponse(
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
            Object reviewedSnapshot,
            CommandReceiptSummaryVO receipt) {
        this(
                confirmationId,
                actorId,
                actionType,
                targetRef,
                expectedTargetVersion,
                draftId,
                revisionNo,
                reviewedDigest,
                audienceDigest,
                confirmedAt,
                status,
                staleReasons,
                reviewedSnapshot,
                receipt,
                List.of());
    }
}
