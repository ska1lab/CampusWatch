package com.campuswatch.module.identity.controller.vo;

import java.util.List;

public record CampusListResponse(String scope, List<CampusSummaryVO> items) {}
