package com.campuswatch.module.incident.controller.vo;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record ReviewTaskRequest(
        @NotNull(message = "feedbackId 不能为空") UUID feedbackId,
        @NotBlank(message = "验收决定 result 不能为空") String result,
        String reason,
        @NotNull(message = "expectedTaskVersion 不能为空")
                @Min(value = 1, message = "expectedTaskVersion 必须 >= 1")
                Long expectedTaskVersion) {}
