package com.campuswatch.module.tracking.service;

import java.time.Instant;
import java.util.UUID;

/**
 * DAL-free service projection of a persisted idempotent execution receipt.
 */
public record CommandReceiptRecord(
        UUID receiptId,
        UUID actorId,
        String operation,
        String idempotencyKey,
        String requestDigest,
        UUID confirmationId,
        UUID resultRef,
        String responseSummaryJson,
        Instant executedAt) {}
