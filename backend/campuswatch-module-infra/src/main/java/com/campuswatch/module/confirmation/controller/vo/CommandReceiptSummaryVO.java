package com.campuswatch.module.confirmation.controller.vo;

import java.util.Map;
import java.util.UUID;

public record CommandReceiptSummaryVO(
        UUID receiptId,
        String operation,
        String idempotencyKey,
        UUID confirmationId,
        UUID resultRef,
        String executedAt,
        Map<String, Object> responseSummary) {}
