package com.campuswatch.module.confirmation.controller.vo;

import java.util.List;

public record RiskDecisionDraftPayloadVO(
        String newRisk, String facts, List<RiskBasisRefVO> basisRefs, String reason) {}
