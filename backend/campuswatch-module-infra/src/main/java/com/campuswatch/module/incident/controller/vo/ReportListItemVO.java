package com.campuswatch.module.incident.controller.vo;

import java.util.UUID;

public record ReportListItemVO(
        UUID reportId,
        UUID reporterId,
        String reporterName,
        UUID occurredCampusId,
        String occurredCampusCode,
        String occurredCampusName,
        String location,
        String description,
        String observedAt,
        String submittedAt,
        UUID sourceDeliveryId,
        UUID sourceNoticeId,
        String sourceNoticeTitle,
        String sourceNoticeKind,
        String reviewStatus,
        String reviewReason,
        String reviewedAt,
        UUID currentIncidentId,
        long attachmentCount,
        long supplementCount,
        long version) {}
