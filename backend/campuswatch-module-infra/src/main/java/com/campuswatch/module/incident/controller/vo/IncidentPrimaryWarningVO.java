package com.campuswatch.module.incident.controller.vo;

import java.util.UUID;

public record IncidentPrimaryWarningVO(
        UUID noticeId, String kind, String title, String firstPublishedAt) {}
