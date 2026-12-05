package com.campuswatch.module.confirmation.controller.vo;

import java.util.UUID;

public record TaskDraftItemVO(
        String itemId,
        String mode,
        String title,
        String requirementDescription,
        Boolean required,
        UUID assigneeId,
        String acceptanceCriteria) {}
