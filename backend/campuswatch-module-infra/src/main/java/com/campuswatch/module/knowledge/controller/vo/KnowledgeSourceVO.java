package com.campuswatch.module.knowledge.controller.vo;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record KnowledgeSourceVO(
        UUID sourceId,
        String sourceCode,
        String title,
        String publisher,
        String publicOrigin,
        String summary,
        UUID createdBy,
        Instant createdAt,
        Instant updatedAt,
        List<KnowledgeVersionSummaryVO> versions) {}
