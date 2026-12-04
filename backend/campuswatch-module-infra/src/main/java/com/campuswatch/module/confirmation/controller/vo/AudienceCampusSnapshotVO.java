package com.campuswatch.module.confirmation.controller.vo;

import java.util.UUID;

public record AudienceCampusSnapshotVO(
        UUID id,
        String code,
        String name,
        long directoryVersion) {}
