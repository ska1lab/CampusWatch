package com.campuswatch.module.knowledge.controller.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record CreateQaAnswerRequest(
        @NotBlank(message = "问题不能为空") @Size(max = 2000, message = "问题长度不能超过 2000 字符")
                String question,
        UUID campusId,
        String contextType,
        UUID contextId,
        UUID parentAnswerId,
        Map<String, String> supplementFacts,
        @Min(value = 1, message = "topK 最小为 1") @Max(value = 12, message = "topK 最大为 12")
                Integer topK,
        Instant asOf) {}
