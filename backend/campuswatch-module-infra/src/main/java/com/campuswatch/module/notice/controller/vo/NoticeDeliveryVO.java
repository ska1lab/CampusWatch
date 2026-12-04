package com.campuswatch.module.notice.controller.vo;

import com.campuswatch.framework.common.security.ActorRole;
import java.util.List;
import java.util.UUID;

public record NoticeDeliveryVO(
        UUID deliveryId,
        UUID noticeId,
        int seq,
        String kind,
        UUID parentDeliveryId,
        String title,
        String body,
        boolean needsAck,
        UUID confirmationId,
        UUID publishedBy,
        String publishedByName,
        String publishedAt,
        List<UUID> campusIds,
        List<ActorRole> targetRoles,
        long totalRecipients,
        long readCount,
        long acknowledgedCount) {}
