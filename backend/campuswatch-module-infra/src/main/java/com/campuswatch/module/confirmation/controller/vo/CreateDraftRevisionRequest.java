package com.campuswatch.module.confirmation.controller.vo;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import tools.jackson.databind.JsonNode;

public record CreateDraftRevisionRequest(
        @NotNull(message = "expectedRevisionNo 不能为空")
                @Min(value = 1, message = "expectedRevisionNo 必须 >= 1")
                Integer expectedRevisionNo,
        @Size(max = 500, message = "编辑原因长度不能超过 500 字符") String editReason,
        @NotNull(message = "payload 不能为空") JsonNode payload,
        List<DraftCitationInputVO> citations) {

    public CreateDraftRevisionRequest(
            Integer expectedRevisionNo, String editReason, JsonNode payload) {
        this(expectedRevisionNo, editReason, payload, null);
    }
}
