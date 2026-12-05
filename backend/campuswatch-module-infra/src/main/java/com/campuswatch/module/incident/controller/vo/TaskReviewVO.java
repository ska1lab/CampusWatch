package com.campuswatch.module.incident.controller.vo;

import java.util.UUID;

public record TaskReviewVO(
        UUID reviewId,
        UUID taskId,
        UUID feedbackId,
        UUID adminId,
        String adminName,
        String result,
        String reason,
        String reviewedAt) {}
