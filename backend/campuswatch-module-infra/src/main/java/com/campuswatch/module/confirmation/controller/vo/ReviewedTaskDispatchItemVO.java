package com.campuswatch.module.confirmation.controller.vo;

import java.util.UUID;

public record ReviewedTaskDispatchItemVO(
        String itemId,
        String mode,
        String title,
        String requirementDescription,
        boolean required,
        UUID assigneeId,
        String assigneeLogin,
        String assigneeName,
        String acceptanceCriteria) {}
