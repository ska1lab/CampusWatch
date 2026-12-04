package com.campuswatch.module.notice.controller.vo;

import com.campuswatch.framework.common.security.ActorRole;
import java.util.UUID;

public record RecipientReceiptVO(
        UUID accountId,
        String login,
        String displayName,
        UUID campusAtPublish,
        String campusCode,
        String campusName,
        ActorRole roleAtPublish,
        String readAt,
        String acknowledgedAt) {}
