package com.campuswatch.module.incident.controller.vo;

public record ReviewTaskResponse(
        boolean replayed, TaskReviewVO review, TaskDetailResponse task) {}
