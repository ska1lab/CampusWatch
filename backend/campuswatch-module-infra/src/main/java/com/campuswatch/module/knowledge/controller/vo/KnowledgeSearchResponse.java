package com.campuswatch.module.knowledge.controller.vo;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record KnowledgeSearchResponse(
        String query,
        Instant asOf,
        List<UUID> effectiveCampusIds,
        int total,
        List<KnowledgeSearchHitVO> items) {}
