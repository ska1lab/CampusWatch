package com.campuswatch.module.identity.service;

import java.util.UUID;

/**
 * Pure service-layer projection of a campus directory entry.
 */
public record CampusSnapshot(
        UUID id,
        String code,
        String name,
        String timeZone,
        long directoryVersion) {}
