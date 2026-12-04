package com.campuswatch.module.incident.controller.vo;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record UpdatePrimaryWarningRequest(
        UUID primaryWarningId,
        @NotNull(message = "expectedVersion 不能为空")
                @Min(value = 1, message = "expectedVersion 必须 >= 1")
                Long expectedVersion,
        @Size(max = 500, message = "说明原因长度不能超过 500 字符") String reason) {}
