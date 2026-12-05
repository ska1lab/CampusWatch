package com.campuswatch.module.confirmation.controller.vo;

import java.util.UUID;

public record DraftCitationInputVO(
        UUID clauseVersionId, Boolean isCritical, String supportedStatement) {}
