package com.campuswatch.module.confirmation.controller.vo;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateActionDraftRequest(
        @NotBlank(message = "actionType 不能为空") String actionType,
        @NotNull(message = "payload 不能为空") @Valid NoticeDraftPayloadVO payload,
        @Size(max = 500, message = "编辑原因长度不能超过 500 字符") String editReason) {}
