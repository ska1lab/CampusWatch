package com.campuswatch.module.knowledge.controller.vo;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record KnowledgeVersionDetailResponse(
        UUID versionId,
        UUID sourceId,
        String sourceCode,
        String sourceTitle,
        String publisher,
        String publicOrigin,
        String edition,
        UUID fileId,
        String originalFilename,
        String mediaType,
        String digest,
        String status,
        String indexStatus,
        String failureStep,
        String failureMessage,
        int indexAttemptCount,
        String scopeType,
        List<CampusRefVO> campuses,
        Instant validFrom,
        Instant validUntil,
        String changeSummary,
        UUID supersedesVersionId,
        UUID reviewedBy,
        Instant reviewedAt,
        String reviewReason,
        long version,
        int clauseCount,
        int chunkCount,
        UUID createdBy,
        Instant createdAt,
        Instant updatedAt,
        List<KnowledgeClauseItemVO> clauses) {}
