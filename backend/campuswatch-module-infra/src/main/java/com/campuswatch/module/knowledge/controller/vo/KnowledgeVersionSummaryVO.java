package com.campuswatch.module.knowledge.controller.vo;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record KnowledgeVersionSummaryVO(
        UUID versionId,
        String edition,
        UUID fileId,
        String originalFilename,
        String status,
        String indexStatus,
        String failureStep,
        String scopeType,
        List<CampusRefVO> campuses,
        Instant validFrom,
        Instant validUntil,
        int clauseCount,
        int chunkCount,
        long version,
        Instant createdAt) {}
