package com.campuswatch.module.knowledge.controller.vo;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record KnowledgeSearchHitVO(
        UUID chunkId,
        UUID clauseVersionId,
        UUID clauseId,
        String clauseKey,
        UUID versionId,
        String edition,
        UUID sourceId,
        String sourceCode,
        String sourceTitle,
        String publisher,
        String locator,
        String clauseTitle,
        String snippet,
        int startOffset,
        int endOffset,
        double score,
        String scopeType,
        List<CampusRefVO> campuses,
        Instant validFrom,
        Instant validUntil,
        UUID fileId) {}
