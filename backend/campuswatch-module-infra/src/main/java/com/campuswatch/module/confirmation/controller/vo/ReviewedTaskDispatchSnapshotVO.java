package com.campuswatch.module.confirmation.controller.vo;

import java.util.List;
import java.util.UUID;

public record ReviewedTaskDispatchSnapshotVO(
        UUID incidentId,
        UUID incidentCampusId,
        String incidentPhase,
        String incidentRisk,
        long incidentVersion,
        String note,
        List<ReviewedTaskDispatchItemVO> selectedItems) {}
