package com.campuswatch.module.identity.controller.vo;

import java.util.List;
import java.util.UUID;

public record CampusResponderListResponse(
        UUID campusId,
        String campusCode,
        String campusName,
        long directoryVersion,
        List<CampusResponderVO> items) {}
