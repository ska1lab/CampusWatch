package com.campuswatch.module.confirmation.controller.vo;

import java.util.List;

public record ActionDraftListResponse(
        int page, int size, long total, List<ActionDraftSummaryVO> items) {}
