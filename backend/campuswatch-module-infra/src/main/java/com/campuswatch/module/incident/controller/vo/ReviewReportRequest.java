package com.campuswatch.module.incident.controller.vo;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record ReviewReportRequest(
        @NotBlank(message = "审核决定 decision 不能为空") String decision,
        @NotNull(message = "expectedVersion 不能为空")
                @Min(value = 1, message = "expectedVersion 必须 >= 1")
                Long expectedVersion,
        UUID targetIncidentId,
        UUID primaryWarningId,
        Boolean adoptSourceWarning,
        @Size(max = 1000, message = "审核说明长度不能超过 1000 字符") String reason) {}
