package com.campuswatch.module.incident.controller.vo;

import com.campuswatch.module.confirmation.controller.vo.ClosureEvidenceRefVO;
import java.util.List;
import java.util.UUID;

public record IncidentClosureVO(
        UUID incidentId,
        String mode,
        String conclusion,
        String noTaskReason,
        List<ClosureEvidenceRefVO> verifiedEvidenceRefs,
        List<ReportAttachmentVO> attachments,
        UUID confirmationId,
        UUID closedBy,
        String closedByName,
        String closedAt,
        String factCutoff) {}
