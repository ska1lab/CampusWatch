package com.campuswatch.module.knowledge.controller.vo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public record CreateQaResolutionRequest(
        @NotEmpty(message = "请至少选择一条已引用的条款版本作为采信依据") List<UUID> adoptedClauseVersionIds,
        @NotBlank(message = "采信理由不能为空") @Size(max = 1000, message = "采信理由长度不能超过 1000 字符")
                String reason) {}
