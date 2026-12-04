package com.campuswatch.module.incident.controller.vo;

import com.campuswatch.module.confirmation.controller.vo.RiskBasisRefVO;
import java.util.List;
import java.util.UUID;

public record RiskDecisionVO(
        UUID decisionId,
        UUID incidentId,
        String previousRisk,
        String newRisk,
        String facts,
        List<RiskBasisRefVO> basisRefs,
        String reason,
        UUID confirmationId,
        UUID decidedBy,
        String decidedByName,
        String decidedAt) {}
