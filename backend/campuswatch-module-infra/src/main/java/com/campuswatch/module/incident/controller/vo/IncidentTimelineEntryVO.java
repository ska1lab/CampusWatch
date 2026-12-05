package com.campuswatch.module.incident.controller.vo;

import java.util.Map;
import java.util.UUID;

public record IncidentTimelineEntryVO(
        UUID factId,
        String domain,
        String kind,
        UUID sourceId,
        long sourceVersion,
        int ordinal,
        UUID actorId,
        String actorLogin,
        String actorName,
        String occurredAt,
        String fromState,
        String toState,
        UUID taskId,
        UUID confirmationId,
        String visibility,
        String summary,
        Map<String, Object> details) {}
