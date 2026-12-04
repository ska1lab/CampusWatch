package com.campuswatch.module.incident.controller.vo;

import java.util.List;
import java.util.UUID;

public record IncidentLinkedReportVO(
        UUID linkId,
        UUID reportId,
        UUID reporterId,
        String reporterName,
        String location,
        String description,
        String observedAt,
        String submittedAt,
        UUID sourceDeliveryId,
        UUID sourceNoticeId,
        String sourceNoticeTitle,
        String linkedAt,
        String linkReason,
        List<ReportAttachmentVO> attachments,
        List<ReportSupplementVO> supplements) {}
