package com.campuswatch.module.incident.controller.vo;

import java.util.List;

public record IncidentClosureReadinessVO(
        boolean canCloseNormal,
        boolean canCloseZeroTask,
        List<String> normalBlockingReasons,
        List<String> zeroTaskBlockingReasons,
        int totalTasks,
        int acceptedTasks,
        int cancelledTasks,
        int openTasks,
        int requiredRequirements,
        int satisfiedRequiredRequirements,
        int waivedRequiredRequirements) {}
