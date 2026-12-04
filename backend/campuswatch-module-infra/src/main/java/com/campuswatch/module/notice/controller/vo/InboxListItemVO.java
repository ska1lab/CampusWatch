package com.campuswatch.module.notice.controller.vo;

import com.campuswatch.framework.common.security.ActorRole;
import java.util.UUID;

public record InboxListItemVO(
        UUID deliveryId,
        UUID noticeId,
        String noticeKind,
        String deliveryKind,
        int seq,
        String title,
        String bodyPreview,
        boolean needsAck,
        String publishedAt,
        String publishedByName,
        UUID campusAtPublish,
        String campusName,
        ActorRole roleAtPublish,
        String readAt,
        String acknowledgedAt) {}
