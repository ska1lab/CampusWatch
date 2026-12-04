package com.campuswatch.module.incident.controller.vo;

import java.util.List;
import java.util.UUID;

public record ReportSupplementVO(
        UUID supplementId,
        UUID authorId,
        String authorName,
        String content,
        String createdAt,
        List<ReportAttachmentVO> attachments) {}
