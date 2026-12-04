package com.campuswatch.module.incident.controller.vo;

import java.util.List;

public record ReportListResponse(int page, int size, long total, List<ReportListItemVO> items) {}
