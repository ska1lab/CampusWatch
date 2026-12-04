package com.campuswatch.module.knowledge.controller.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public record KnowledgeSearchRequest(
        @NotBlank(message = "检索关键词不能为空") @Size(max = 500, message = "检索语句不能超过 500 字符")
                String query,
        UUID campusId,
        UUID sourceId,
        @Min(value = 1, message = "topK 必须大于等于 1") @Max(value = 20, message = "topK 不能超过 20")
                Integer topK,
        Instant asOf) {}
