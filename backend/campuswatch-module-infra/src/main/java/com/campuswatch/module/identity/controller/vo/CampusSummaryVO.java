package com.campuswatch.module.identity.controller.vo;

import java.util.UUID;

public record CampusSummaryVO(
        UUID id, String code, String name, String timeZone, long directoryVersion) {}
