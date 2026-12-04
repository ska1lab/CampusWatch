package com.campuswatch.module.file.service;

import java.time.Instant;
import java.util.UUID;

public record FileAssetSnapshot(
        UUID fileId,
        UUID uploaderId,
        FilePurpose purpose,
        String originalFilename,
        String mediaType,
        long size,
        String digest,
        String validationStatus,
        Instant createdAt) {}
