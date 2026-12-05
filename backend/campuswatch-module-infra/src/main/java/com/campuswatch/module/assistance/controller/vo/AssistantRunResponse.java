package com.campuswatch.module.assistance.controller.vo;

import java.util.List;
import java.util.UUID;

public record AssistantRunResponse(
        UUID runId,
        UUID actorId,
        UUID parentRunId,
        String contextType,
        UUID contextId,
        UUID campusId,
        String mode,
        String status,
        String summaryText,
        List<AssistantMissingFactVO> missingFacts,
        List<AssistantVerifiedMaterialVO> verifiedMaterials,
        List<AssistantToolCallVO> toolCalls,
        List<UUID> generatedDraftIds,
        String modelName,
        String promptVersion,
        AssistantUsageVO usage,
        String failureStep,
        String errorCode,
        String errorMessage,
        String createdAt,
        String completedAt) {}
