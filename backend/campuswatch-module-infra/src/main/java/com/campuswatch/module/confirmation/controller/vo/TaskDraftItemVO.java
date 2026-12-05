package com.campuswatch.module.confirmation.controller.vo;

import java.util.UUID;

public record TaskDraftItemVO(
        String itemId,
        String mode,
        String title,
        String requirementDescription,
        Boolean required,
        UUID assigneeId,
        String acceptanceCriteria,
        UUID targetTaskId,
        Long expectedTaskVersion,
        String reason) {

    public TaskDraftItemVO(
            String itemId,
            String mode,
            String title,
            String requirementDescription,
            Boolean required,
            UUID assigneeId,
            String acceptanceCriteria) {
        this(
                itemId,
                mode,
                title,
                requirementDescription,
                required,
                assigneeId,
                acceptanceCriteria,
                null,
                null,
                null);
    }
}
