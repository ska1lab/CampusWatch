package com.campuswatch.module.incident.controller.vo;

import java.util.List;

public record IncidentListResponse(int page, int size, long total, List<IncidentSummaryVO> items) {}
