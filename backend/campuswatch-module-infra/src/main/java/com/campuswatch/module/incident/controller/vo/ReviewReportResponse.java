package com.campuswatch.module.incident.controller.vo;

public record ReviewReportResponse(
        boolean replayed,
        String decision,
        ReportDetailResponse report,
        IncidentSummaryVO incident) {}
