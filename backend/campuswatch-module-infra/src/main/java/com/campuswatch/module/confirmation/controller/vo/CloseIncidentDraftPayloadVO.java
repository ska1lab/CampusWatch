package com.campuswatch.module.confirmation.controller.vo;

import java.util.List;
import java.util.UUID;

public record CloseIncidentDraftPayloadVO(
        String mode,
        String conclusion,
        String noTaskReason,
        List<ClosureEvidenceRefVO> verifiedEvidenceRefs,
        List<UUID> attachmentIds) {}
