package com.campuswatch.module.incident.controller.vo;

import java.util.UUID;

public record ReportSourceDeliveryVO(
        UUID deliveryId,
        UUID noticeId,
        String noticeKind,
        int seq,
        String title,
        String publishedAt) {}
