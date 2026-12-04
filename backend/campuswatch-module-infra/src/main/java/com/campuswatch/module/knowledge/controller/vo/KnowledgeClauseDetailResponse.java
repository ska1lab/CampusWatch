package com.campuswatch.module.knowledge.controller.vo;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record KnowledgeClauseDetailResponse(
        UUID clauseVersionId,
        UUID clauseId,
        String clauseKey,
        long materialRevision,
        String locator,
        String clauseTitle,
        String originalText,
        Instant validFrom,
        Instant validUntil,
        Instant withdrawnAt,
        SourceInfo source,
        VersionInfo version,
        AdjacentClauseRef prevClause,
        AdjacentClauseRef nextClause,
        List<ChunkRef> chunks) {

    public record SourceInfo(
            UUID sourceId,
            String sourceCode,
            String title,
            String publisher,
            String publicOrigin) {}

    public record VersionInfo(
            UUID versionId,
            String edition,
            String status,
            String indexStatus,
            String scopeType,
            List<CampusRefVO> campuses,
            Instant validFrom,
            Instant validUntil,
            UUID supersedesVersionId,
            UUID fileId,
            String originalFilename,
            String mediaType) {}

    public record AdjacentClauseRef(
            UUID clauseVersionId, String clauseKey, String locator, String clauseTitle) {}

    public record ChunkRef(UUID chunkId, int ordinal, int startOffset, int endOffset) {}
}
