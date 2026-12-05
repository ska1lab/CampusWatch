package com.campuswatch.module.confirmation.controller.vo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

public record CreateActionDraftRequest(
        @NotBlank(message = "actionType 不能为空") String actionType,
        UUID targetRef,
        @NotNull(message = "payload 不能为空") JsonNode payload,
        @Size(max = 500, message = "编辑原因长度不能超过 500 字符") String editReason,
        List<DraftCitationInputVO> citations) {

    public CreateActionDraftRequest(
            String actionType, UUID targetRef, JsonNode payload, String editReason) {
        this(actionType, targetRef, payload, editReason, null);
    }
}
