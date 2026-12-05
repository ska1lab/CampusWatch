package com.campuswatch.module.incident.controller.vo;

import java.util.List;
import java.util.UUID;

public record IncidentTimelineResponse(
        UUID incidentId,
        UUID campusId,
        String campusCode,
        String campusName,
        String phase,
        String currentRisk,
        long version,
        int page,
        int size,
        long total,
        List<IncidentTimelineEntryVO> items) {}
