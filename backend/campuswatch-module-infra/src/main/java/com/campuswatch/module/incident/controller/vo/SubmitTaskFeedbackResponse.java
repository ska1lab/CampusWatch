package com.campuswatch.module.incident.controller.vo;

public record SubmitTaskFeedbackResponse(
        boolean replayed, TaskFeedbackVO feedback, TaskDetailResponse task) {}
