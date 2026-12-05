package com.campuswatch.module.incident.controller.vo;

import java.util.List;
import java.util.UUID;

public record TaskFeedbackVO(
        UUID feedbackId,
        UUID taskId,
        UUID authorId,
        String authorName,
        String kind,
        String content,
        long assignmentVersion,
        long taskVersion,
        String submittedAt,
        List<ReportAttachmentVO> attachments,
        TaskReviewVO review) {}
