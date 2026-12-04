package com.campuswatch.module.confirmation.controller.vo;

import java.util.UUID;

public record RiskBasisRefVO(
        UUID clauseVersionId,
        String clauseKey,
        String locator,
        String edition,
        String sourceTitle,
        String note) {}
