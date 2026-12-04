package com.campuswatch.module.notice.controller.vo;

import java.util.List;
import java.util.UUID;

public record DeliveryRecipientsResponse(
        UUID noticeId,
        UUID deliveryId,
        int seq,
        boolean needsAck,
        long totalRecipients,
        long readCount,
        long acknowledgedCount,
        int page,
        int size,
        long total,
        List<RecipientReceiptVO> items) {}
