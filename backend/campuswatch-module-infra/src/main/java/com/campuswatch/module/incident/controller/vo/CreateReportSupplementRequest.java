package com.campuswatch.module.incident.controller.vo;

import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public record CreateReportSupplementRequest(
        @Size(max = 4000, message = "补充说明长度不能超过 4000 字符") String content,
        List<UUID> attachmentIds) {}
