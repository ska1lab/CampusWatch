package com.campuswatch.module.notice.controller.vo;

import java.util.UUID;

public record InboxReceiptResponse(
        UUID deliveryId,
        UUID noticeId,
        boolean needsAck,
        String readAt,
        String acknowledgedAt) {}
