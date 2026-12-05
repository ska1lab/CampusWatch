package com.campuswatch.module.incident.controller.vo;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

public record SubmitTaskFeedbackRequest(
        @NotBlank(message = "反馈类型 kind 不能为空") String kind,
        @NotBlank(message = "反馈说明 content 不能为空") String content,
        @NotNull(message = "expectedTaskVersion 不能为空")
                @Min(value = 1, message = "expectedTaskVersion 必须 >= 1")
                Long expectedTaskVersion,
        List<UUID> attachmentIds) {}
