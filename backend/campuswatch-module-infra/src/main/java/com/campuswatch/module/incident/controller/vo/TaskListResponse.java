package com.campuswatch.module.incident.controller.vo;

import java.util.List;

public record TaskListResponse(int page, int size, long total, List<TaskSummaryVO> items) {}
