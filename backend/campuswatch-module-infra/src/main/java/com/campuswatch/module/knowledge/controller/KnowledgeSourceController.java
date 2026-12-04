package com.campuswatch.module.knowledge.controller;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.security.CurrentActor;
import com.campuswatch.framework.web.trace.TraceIdFilter;
import com.campuswatch.module.knowledge.controller.vo.CreateKnowledgeSourceRequest;
import com.campuswatch.module.knowledge.controller.vo.CreateKnowledgeVersionRequest;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSourceListResponse;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSourceVO;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeVersionDetailResponse;
import com.campuswatch.module.knowledge.service.KnowledgeManagementService;
import com.campuswatch.module.knowledge.service.KnowledgeManagementService.CreateSourceResult;
import com.campuswatch.module.knowledge.service.KnowledgeManagementService.CreateVersionResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/knowledge/sources")
public class KnowledgeSourceController {

    private final KnowledgeManagementService managementService;

    public KnowledgeSourceController(KnowledgeManagementService managementService) {
        this.managementService = managementService;
    }

    @GetMapping
    public KnowledgeSourceListResponse listSources(
            @CurrentActor AuthenticatedActor actor,
            @RequestParam(value = "campusId", required = false) UUID campusId,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        return managementService.listSources(actor, campusId, keyword, page, size);
    }

    @PostMapping
    public ResponseEntity<KnowledgeSourceVO> createSource(
            @CurrentActor AuthenticatedActor actor,
            @Valid @RequestBody CreateKnowledgeSourceRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        CreateSourceResult result = managementService.createSource(actor, request, idempotencyKey);
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(result.source());
    }

    @PostMapping("/{sourceId}/versions")
    public ResponseEntity<KnowledgeVersionDetailResponse> createVersion(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable("sourceId") UUID sourceId,
            @Valid @RequestBody CreateKnowledgeVersionRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest httpRequest) {
        CreateVersionResult result =
                managementService.createVersion(
                        actor,
                        sourceId,
                        request,
                        idempotencyKey,
                        TraceIdFilter.resolveTraceId(httpRequest));
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(result.version());
    }
}
