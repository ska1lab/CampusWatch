package com.campuswatch.module.confirmation.controller.vo;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record DismissActionDraftRequest(
        @NotNull(message = "expectedRevisionNo 不能为空")
                @Min(value = 1, message = "expectedRevisionNo 必须 >= 1")
                Integer expectedRevisionNo,
        @NotBlank(message = "驳回理由 reason 不能为空")
                @Size(max = 500, message = "驳回理由长度不能超过 500 字符")
                String reason) {}
