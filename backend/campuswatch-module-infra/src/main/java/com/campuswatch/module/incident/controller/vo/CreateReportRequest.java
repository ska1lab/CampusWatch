package com.campuswatch.module.incident.controller.vo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CreateReportRequest(
        @NotNull(message = "发生校区 occurredCampusId 不能为空") UUID occurredCampusId,
        @NotBlank(message = "可定位地点 location 不能为空")
                @Size(max = 200, message = "可定位地点长度不能超过 200 字符")
                String location,
        @NotBlank(message = "现场描述 description 不能为空")
                @Size(max = 4000, message = "现场描述长度不能超过 4000 字符")
                String description,
        Instant observedAt,
        UUID sourceDeliveryId,
        List<UUID> attachmentIds) {}
