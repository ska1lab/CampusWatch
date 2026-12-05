package com.campuswatch.module.incident.controller.vo;

import java.util.UUID;

public record CorrectReportLinkResponse(
        boolean replayed,
        UUID receiptId,
        UUID reportId,
        long reportVersion,
        UUID previousIncidentId,
        UUID incidentId,
        UUID linkId,
        String correctedAt) {}
