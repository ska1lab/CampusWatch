package com.campuswatch.module.confirmation.controller;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.security.CurrentActor;
import com.campuswatch.framework.web.trace.TraceIdFilter;
import com.campuswatch.module.confirmation.controller.vo.ActionConfirmationResponse;
import com.campuswatch.module.confirmation.controller.vo.ActionDraftResponse;
import com.campuswatch.module.confirmation.controller.vo.ConfirmActionDraftRequest;
import com.campuswatch.module.confirmation.controller.vo.CreateActionDraftRequest;
import com.campuswatch.module.confirmation.controller.vo.CreateDraftRevisionRequest;
import com.campuswatch.module.confirmation.service.ActionDraftService;
import com.campuswatch.module.confirmation.service.ActionDraftService.ConfirmationCreationResult;
import com.campuswatch.module.confirmation.service.ActionDraftService.DraftCreationResult;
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
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/action-drafts")
public class ActionDraftController {

    private final ActionDraftService actionDraftService;

    public ActionDraftController(ActionDraftService actionDraftService) {
        this.actionDraftService = actionDraftService;
    }

    @PostMapping
    public ResponseEntity<ActionDraftResponse> createDraft(
            @CurrentActor AuthenticatedActor actor,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateActionDraftRequest request,
            HttpServletRequest httpRequest) {
        DraftCreationResult result =
                actionDraftService.createDraft(
                        actor, request, idempotencyKey, TraceIdFilter.resolveTraceId(httpRequest));
        HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(result.response());
    }

    @GetMapping("/{draftId}")
    public ActionDraftResponse getDraft(
            @CurrentActor AuthenticatedActor actor, @PathVariable UUID draftId) {
        return actionDraftService.getDraft(actor, draftId);
    }

    @PostMapping("/{draftId}/revisions")
    public ResponseEntity<ActionDraftResponse> addRevision(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable UUID draftId,
            @Valid @RequestBody CreateDraftRevisionRequest request,
            HttpServletRequest httpRequest) {
        ActionDraftResponse response =
                actionDraftService.addRevision(
                        actor, draftId, request, TraceIdFilter.resolveTraceId(httpRequest));
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/{draftId}/confirmations")
    public ResponseEntity<ActionConfirmationResponse> confirmDraft(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable UUID draftId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ConfirmActionDraftRequest request,
            HttpServletRequest httpRequest) {
        ConfirmationCreationResult result =
                actionDraftService.confirmDraft(
                        actor,
                        draftId,
                        request,
                        idempotencyKey,
                        TraceIdFilter.resolveTraceId(httpRequest));
        HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(result.response());
    }
}
