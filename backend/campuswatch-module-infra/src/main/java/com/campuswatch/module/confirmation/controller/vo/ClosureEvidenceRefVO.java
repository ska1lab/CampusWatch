package com.campuswatch.module.confirmation.controller.vo;

import java.util.UUID;

public record ClosureEvidenceRefVO(
        String title, String summary, String refType, UUID refId) {}
