package com.campuswatch.module.incident.controller.vo;

import java.util.UUID;

public record ExecuteIncidentClosureResponse(
        boolean replayed,
        UUID receiptId,
        UUID confirmationId,
        IncidentClosureVO closure,
        IncidentSummaryVO incident) {}
