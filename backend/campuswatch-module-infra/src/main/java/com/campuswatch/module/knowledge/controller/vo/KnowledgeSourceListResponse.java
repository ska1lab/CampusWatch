package com.campuswatch.module.knowledge.controller.vo;

import java.util.List;

public record KnowledgeSourceListResponse(
        int page, int size, long total, List<KnowledgeSourceVO> items) {}
