package com.campuswatch.module.confirmation.controller.vo;

import java.util.UUID;

public record TaskCancellationDraftPayloadVO(
        UUID incidentId, Long expectedIncidentVersion, String reason, String waiverReason) {}
