package com.campuswatch.module.incident.controller.vo;

import java.util.UUID;

public record TaskBasisCitationVO(
        UUID clauseVersionId,
        UUID clauseId,
        long recordedMaterialRevision,
        boolean isCritical,
        String supportedStatement,
        String locator,
        String edition,
        String sourceTitle) {}
