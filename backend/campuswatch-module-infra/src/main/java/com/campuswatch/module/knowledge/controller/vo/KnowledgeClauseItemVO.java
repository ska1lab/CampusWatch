package com.campuswatch.module.knowledge.controller.vo;

import java.time.Instant;
import java.util.UUID;

public record KnowledgeClauseItemVO(
        UUID clauseVersionId,
        UUID clauseId,
        String clauseKey,
        String locator,
        String clauseTitle,
        String originalText,
        long materialRevision,
        int chunkCount,
        Instant validFrom,
        Instant validUntil,
        Instant withdrawnAt) {}
