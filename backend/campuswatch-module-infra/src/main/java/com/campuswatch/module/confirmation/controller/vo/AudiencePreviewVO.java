package com.campuswatch.module.confirmation.controller.vo;

import com.campuswatch.framework.common.security.ActorRole;
import java.util.List;

public record AudiencePreviewVO(
        int totalCount,
        String audienceDigest,
        List<AudienceCampusSnapshotVO> campuses,
        List<ActorRole> targetRoles,
        List<AudienceRecipientPreviewVO> recipients) {}
