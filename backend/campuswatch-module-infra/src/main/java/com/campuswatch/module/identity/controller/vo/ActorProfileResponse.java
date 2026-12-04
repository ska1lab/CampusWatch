package com.campuswatch.module.identity.controller.vo;

import com.campuswatch.framework.common.security.ActorRole;
import java.util.List;
import java.util.UUID;

public record ActorProfileResponse(
        UUID accountId,
        String login,
        String displayName,
        ActorRole role,
        CampusSummaryVO homeCampus,
        List<CampusSummaryVO> authorizedCampuses,
        List<PortalEntryVO> entries,
        String sessionExpiresAt) {}
