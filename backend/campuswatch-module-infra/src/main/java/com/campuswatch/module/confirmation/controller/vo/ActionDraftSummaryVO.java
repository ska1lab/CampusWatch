package com.campuswatch.module.confirmation.controller.vo;

import java.util.UUID;

public record ActionDraftSummaryVO(
        UUID draftId,
        UUID sourceRunId,
        String origin,
        String actionType,
        UUID targetRef,
        String status,
        int currentRevisionNo,
        UUID authorId,
        String titleSummary,
        int citationCount,
        boolean hasInvalidCriticalCitations,
        String createdAt,
        String updatedAt) {}
