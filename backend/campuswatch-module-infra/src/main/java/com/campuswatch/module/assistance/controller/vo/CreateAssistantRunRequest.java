package com.campuswatch.module.assistance.controller.vo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;
import java.util.UUID;

public record CreateAssistantRunRequest(
        @NotBlank(message = "contextType 不能为空") String contextType,
        @NotNull(message = "contextId 不能为空") UUID contextId,
        @NotBlank(message = "mode 不能为空") String mode,
        @Size(max = 2000, message = "指令或补充说明长度不能超过 2000 字符") String instruction,
        UUID parentRunId,
        Map<String, String> supplementFacts) {}
