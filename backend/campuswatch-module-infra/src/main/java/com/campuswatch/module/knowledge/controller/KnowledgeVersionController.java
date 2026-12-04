package com.campuswatch.module.knowledge.controller;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.security.CurrentActor;
import com.campuswatch.framework.web.trace.TraceIdFilter;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeVersionDetailResponse;
import com.campuswatch.module.knowledge.controller.vo.ReviewKnowledgeVersionRequest;
import com.campuswatch.module.knowledge.service.KnowledgeManagementService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/knowledge/versions")
public class KnowledgeVersionController {

    private final KnowledgeManagementService managementService;

    public KnowledgeVersionController(KnowledgeManagementService managementService) {
        this.managementService = managementService;
    }

    @GetMapping("/{versionId}")
    public KnowledgeVersionDetailResponse getVersionDetail(
            @CurrentActor AuthenticatedActor actor, @PathVariable("versionId") UUID versionId) {
        return managementService.getVersionDetail(actor, versionId);
    }

    @PostMapping("/{versionId}/reviews")
    public KnowledgeVersionDetailResponse reviewVersion(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable("versionId") UUID versionId,
            @Valid @RequestBody ReviewKnowledgeVersionRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest httpRequest) {
        return managementService.reviewVersion(
                actor,
                versionId,
                request,
                idempotencyKey,
                TraceIdFilter.resolveTraceId(httpRequest));
    }

    @PostMapping("/{versionId}/index-attempts")
    public KnowledgeVersionDetailResponse retryIndexAttempt(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable("versionId") UUID versionId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest httpRequest) {
        return managementService.retryIndexAttempt(
                actor, versionId, idempotencyKey, TraceIdFilter.resolveTraceId(httpRequest));
    }
}
