package com.campuswatch.module.file.controller.vo;

import java.time.Instant;
import java.util.UUID;

public record FileAssetResponse(
        UUID fileId,
        UUID uploaderId,
        String purpose,
        String originalFilename,
        String mediaType,
        long size,
        String digest,
        String validationStatus,
        Instant createdAt) {}
