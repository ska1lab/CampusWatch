package com.campuswatch.module.confirmation.controller.vo;

import com.campuswatch.framework.common.security.ActorRole;
import java.util.UUID;

public record AudienceRecipientPreviewVO(
        UUID accountId,
        String login,
        String displayName,
        ActorRole role,
        UUID campusId,
        String campusCode,
        String campusName) {}
