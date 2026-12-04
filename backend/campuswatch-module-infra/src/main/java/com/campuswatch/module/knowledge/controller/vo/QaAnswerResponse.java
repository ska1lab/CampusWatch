package com.campuswatch.module.knowledge.controller.vo;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record QaAnswerResponse(
        UUID answerId,
        UUID askerId,
        UUID parentAnswerId,
        String contextType,
        UUID contextId,
        UUID campusId,
        List<UUID> effectiveCampusIds,
        String question,
        Map<String, String> supplementFacts,
        Instant retrievedAt,
        String status,
        String answerText,
        List<QaClaimVO> claims,
        List<QaCitationVO> citations,
        List<QaMissingFactVO> missingFacts,
        String conflictSummary,
        List<QaConflictGroupVO> conflictGroups,
        List<QaResolutionVO> resolutions,
        String modelName,
        String promptVersion,
        QaUsageVO usage,
        String errorCode,
        String errorMessage,
        Instant createdAt) {}
