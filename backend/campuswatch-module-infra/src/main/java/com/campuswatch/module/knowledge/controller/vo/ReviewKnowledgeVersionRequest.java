package com.campuswatch.module.knowledge.controller.vo;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ReviewKnowledgeVersionRequest(
        @NotBlank(message = "审核决定不能为空") String decision,
        @NotNull(message = "expectedVersion 不能为空") @Min(value = 1, message = "expectedVersion 必须大于等于 1")
                Long expectedVersion,
        @NotBlank(message = "审核理由不能为空") @Size(max = 1000, message = "审核理由不能超过 1000 字符")
                String reason,
        Instant validFrom,
        Instant validUntil,
        UUID supersedesVersionId,
        List<String> materialChangedClauseKeys) {}
