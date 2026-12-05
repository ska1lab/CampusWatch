package com.campuswatch.module.knowledge.controller.vo;

import java.util.List;
import java.util.UUID;

public record QaConflictGroupVO(
        String topic, String sideALabel, String sideBLabel, List<UUID> clauseVersionIds) {}
