package com.campuswatch.module.notice.controller.vo;

import com.campuswatch.framework.common.security.ActorRole;
import java.util.List;
import java.util.UUID;

public record NoticeListItemVO(
        UUID noticeId,
        String kind,
        String title,
        UUID issuedBy,
        String issuedByName,
        String firstPublishedAt,
        long version,
        UUID latestDeliveryId,
        int latestSeq,
        String latestDeliveryKind,
        boolean needsAck,
        List<UUID> campusIds,
        List<ActorRole> targetRoles,
        long totalRecipients,
        long readCount,
        long acknowledgedCount) {}
