package com.campuswatch.framework.common.file;

/**
 * Immutable result returned by {@link FileSecurityValidator} after file verification.
 */
public record ValidatedFile(
        String sanitizedFilename,
        String mediaType,
        long sizeBytes,
        String sha256Digest) {}
