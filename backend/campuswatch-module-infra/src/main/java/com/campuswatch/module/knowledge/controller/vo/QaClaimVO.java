package com.campuswatch.module.knowledge.controller.vo;

import java.util.List;
import java.util.UUID;

public record QaClaimVO(
        int claimNo,
        String statement,
        boolean supported,
        String evidenceStatus,
        List<UUID> citationIds) {}
