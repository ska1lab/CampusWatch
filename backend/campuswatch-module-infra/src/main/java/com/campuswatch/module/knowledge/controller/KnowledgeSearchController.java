package com.campuswatch.module.knowledge.controller;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.security.CurrentActor;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeClauseDetailResponse;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSearchRequest;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSearchResponse;
import com.campuswatch.module.knowledge.service.KnowledgeSearchService;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/knowledge")
public class KnowledgeSearchController {

    private final KnowledgeSearchService searchService;

    public KnowledgeSearchController(KnowledgeSearchService searchService) {
        this.searchService = searchService;
    }

    @PostMapping("/search")
    public KnowledgeSearchResponse search(
            @CurrentActor AuthenticatedActor actor,
            @Valid @RequestBody KnowledgeSearchRequest request) {
        return searchService.search(actor, request);
    }

    @GetMapping("/clauses/{clauseVersionId}")
    public KnowledgeClauseDetailResponse getClauseDetail(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable("clauseVersionId") UUID clauseVersionId) {
        return searchService.getClauseDetail(actor, clauseVersionId);
    }
}
