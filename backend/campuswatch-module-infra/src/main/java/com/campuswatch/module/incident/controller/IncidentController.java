package com.campuswatch.module.incident.controller;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.security.CurrentActor;
import com.campuswatch.framework.web.trace.TraceIdFilter;
import com.campuswatch.module.incident.controller.vo.ExecuteIncidentClosureRequest;
import com.campuswatch.module.incident.controller.vo.ExecuteIncidentClosureResponse;
import com.campuswatch.module.incident.controller.vo.ExecuteRiskDecisionRequest;
import com.campuswatch.module.incident.controller.vo.ExecuteRiskDecisionResponse;
import com.campuswatch.module.incident.controller.vo.ExecuteTaskDispatchRequest;
import com.campuswatch.module.incident.controller.vo.ExecuteTaskDispatchResponse;
import com.campuswatch.module.incident.controller.vo.IncidentDetailResponse;
import com.campuswatch.module.incident.controller.vo.IncidentListResponse;
import com.campuswatch.module.incident.controller.vo.IncidentTimelineResponse;
import com.campuswatch.module.incident.controller.vo.UpdatePrimaryWarningRequest;
import com.campuswatch.module.incident.service.IncidentClosureService;
import com.campuswatch.module.incident.service.IncidentService;
import com.campuswatch.module.incident.service.IncidentTimelineService;
import com.campuswatch.module.incident.service.TaskDispatchService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/incidents")
public class IncidentController {

    private final IncidentService incidentService;
    private final ObjectProvider<TaskDispatchService> taskDispatchServiceProvider;
    private final ObjectProvider<IncidentClosureService> incidentClosureServiceProvider;
    private final ObjectProvider<IncidentTimelineService> incidentTimelineServiceProvider;

    public IncidentController(
            IncidentService incidentService,
            ObjectProvider<TaskDispatchService> taskDispatchServiceProvider,
            ObjectProvider<IncidentClosureService> incidentClosureServiceProvider,
            ObjectProvider<IncidentTimelineService> incidentTimelineServiceProvider) {
        this.incidentService = incidentService;
        this.taskDispatchServiceProvider = taskDispatchServiceProvider;
        this.incidentClosureServiceProvider = incidentClosureServiceProvider;
        this.incidentTimelineServiceProvider = incidentTimelineServiceProvider;
    }

    @GetMapping
    public IncidentListResponse listIncidents(
            @CurrentActor AuthenticatedActor actor,
            @RequestParam(required = false) UUID campusId,
            @RequestParam(required = false) String phase,
            @RequestParam(required = false) String riskLevel,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return incidentService.listIncidents(actor, campusId, phase, riskLevel, page, size);
    }

    @GetMapping("/{incidentId}")
    public IncidentDetailResponse getIncidentDetail(
            @CurrentActor AuthenticatedActor actor, @PathVariable UUID incidentId) {
        return incidentService.getIncidentDetail(actor, incidentId);
    }

    @PutMapping("/{incidentId}/primary-warning")
    public IncidentDetailResponse updatePrimaryWarning(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable UUID incidentId,
            @Valid @RequestBody UpdatePrimaryWarningRequest request,
            HttpServletRequest httpRequest) {
        return incidentService.updatePrimaryWarning(
                actor, incidentId, request, TraceIdFilter.resolveTraceId(httpRequest));
    }

    @PostMapping("/{incidentId}/risk-decisions")
    public ResponseEntity<ExecuteRiskDecisionResponse> executeRiskDecision(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable UUID incidentId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ExecuteRiskDecisionRequest request,
            HttpServletRequest httpRequest) {
        ExecuteRiskDecisionResponse response =
                incidentService.executeRiskDecision(
                        actor,
                        incidentId,
                        request,
                        idempotencyKey,
                        TraceIdFilter.resolveTraceId(httpRequest));
        HttpStatus status = response.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(response);
    }

    @PostMapping("/{incidentId}/dispatches")
    public ResponseEntity<ExecuteTaskDispatchResponse> executeTaskDispatch(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable UUID incidentId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ExecuteTaskDispatchRequest request,
            HttpServletRequest httpRequest) {
        ExecuteTaskDispatchResponse response =
                taskDispatchServiceProvider
                        .getObject()
                        .executeDispatch(
                                actor,
                                incidentId,
                                request,
                                idempotencyKey,
                                TraceIdFilter.resolveTraceId(httpRequest));
        HttpStatus status = response.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(response);
    }

    @PostMapping("/{incidentId}/closures")
    public ResponseEntity<ExecuteIncidentClosureResponse> executeIncidentClosure(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable UUID incidentId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ExecuteIncidentClosureRequest request,
            HttpServletRequest httpRequest) {
        ExecuteIncidentClosureResponse response =
                incidentClosureServiceProvider
                        .getObject()
                        .executeClosure(
                                actor,
                                incidentId,
                                request,
                                idempotencyKey,
                                TraceIdFilter.resolveTraceId(httpRequest));
        HttpStatus status = response.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(response);
    }

    @GetMapping("/{incidentId}/timeline")
    public IncidentTimelineResponse getIncidentTimeline(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable UUID incidentId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "50") int size) {
        return incidentTimelineServiceProvider
                .getObject()
                .getIncidentTimeline(actor, incidentId, page, size);
    }
}
