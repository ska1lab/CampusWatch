package com.campuswatch.module.confirmation.controller.vo;

import java.util.UUID;

public record DraftCitationVO(
        UUID citationId,
        UUID clauseVersionId,
        UUID clauseId,
        long recordedMaterialRevision,
        Long currentMaterialRevision,
        boolean isCritical,
        boolean validNow,
        String invalidReason,
        String supportedStatement,
        String locator,
        String edition,
        String sourceTitle) {}
