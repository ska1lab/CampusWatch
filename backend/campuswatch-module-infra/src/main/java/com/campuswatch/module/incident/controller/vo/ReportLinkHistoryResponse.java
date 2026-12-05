package com.campuswatch.module.incident.controller.vo;

import java.util.List;
import java.util.UUID;

public record ReportLinkHistoryResponse(UUID reportId, int page, int size, long total, List<Item> items) {
    public record Item(
            UUID linkId,
            UUID incidentId,
            UUID campusId,
            String validFrom,
            String validTo,
            UUID operatorId,
            String reason) {}
}
