package com.campuswatch.module.incident.controller.vo;

import java.util.List;
import java.util.UUID;

public record ReportDetailResponse(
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
        ReportSourceDeliveryVO sourceDelivery,
        String reviewStatus,
        String reviewReason,
        UUID reviewedBy,
        String reviewedByName,
        String reviewedAt,
        ReportCurrentLinkVO currentLink,
        List<ReportAttachmentVO> attachments,
        List<ReportSupplementVO> supplements,
        long version) {}
