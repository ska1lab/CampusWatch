package com.campuswatch.module.knowledge.controller.vo;

import java.util.UUID;

public record QaCitationVO(
        UUID citationId,
        int claimNo,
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
        String quotedRange,
        int startOffset,
        int endOffset,
        String quotedText,
        double score,
        String conflictSide) {}
