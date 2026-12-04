package com.campuswatch.module.knowledge.controller.vo;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record QaResolutionVO(
        UUID resolutionId,
        UUID answerId,
        UUID adminId,
        String adminDisplayName,
        List<UUID> adoptedClauseVersionIds,
        String reason,
        Instant decidedAt) {}
