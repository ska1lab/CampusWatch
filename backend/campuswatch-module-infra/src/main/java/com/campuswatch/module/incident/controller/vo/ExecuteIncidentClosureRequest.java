package com.campuswatch.module.incident.controller.vo;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record ExecuteIncidentClosureRequest(
        @NotNull(message = "confirmationId 不能为空") UUID confirmationId,
        @NotNull(message = "expectedIncidentVersion 不能为空")
                @Min(value = 1, message = "expectedIncidentVersion 必须 >= 1")
                Long expectedIncidentVersion) {}
