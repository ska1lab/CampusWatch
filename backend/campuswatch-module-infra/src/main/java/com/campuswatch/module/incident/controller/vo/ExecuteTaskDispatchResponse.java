package com.campuswatch.module.incident.controller.vo;

import java.util.List;
import java.util.UUID;

public record ExecuteTaskDispatchResponse(
        boolean replayed,
        UUID receiptId,
        UUID confirmationId,
        UUID incidentId,
        String incidentPhase,
        long incidentVersion,
        String dispatchedAt,
        List<TaskSummaryVO> tasks) {}
