package com.campuswatch.module.incident.controller;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.security.CurrentActor;
import com.campuswatch.framework.web.trace.TraceIdFilter;
import com.campuswatch.module.incident.controller.vo.ExecuteTaskCancellationRequest;
import com.campuswatch.module.incident.controller.vo.ExecuteTaskCancellationResponse;
import com.campuswatch.module.incident.controller.vo.ReviewTaskRequest;
import com.campuswatch.module.incident.controller.vo.ReviewTaskResponse;
import com.campuswatch.module.incident.controller.vo.SubmitTaskFeedbackRequest;
import com.campuswatch.module.incident.controller.vo.SubmitTaskFeedbackResponse;
import com.campuswatch.module.incident.controller.vo.TaskDetailResponse;
import com.campuswatch.module.incident.controller.vo.TaskListResponse;
import com.campuswatch.module.incident.service.TaskDispatchService;
import com.campuswatch.module.incident.service.TaskLifecycleService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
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
@RequestMapping("/api/v1/tasks")
public class TaskController {

    private final TaskDispatchService taskDispatchService;
    private final ObjectProvider<TaskLifecycleService> taskLifecycleServiceProvider;

    public TaskController(
            TaskDispatchService taskDispatchService,
            ObjectProvider<TaskLifecycleService> taskLifecycleServiceProvider) {
        this.taskDispatchService = taskDispatchService;
        this.taskLifecycleServiceProvider = taskLifecycleServiceProvider;
    }

    @GetMapping
    public TaskListResponse listTasks(
            @CurrentActor AuthenticatedActor actor,
            @RequestParam(required = false) UUID incidentId,
            @RequestParam(required = false) UUID campusId,
            @RequestParam(required = false) UUID assigneeId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return taskDispatchService.listTasks(
                actor, incidentId, campusId, assigneeId, status, page, size);
    }

    @GetMapping("/{taskId}")
    public TaskDetailResponse getTaskDetail(
            @CurrentActor AuthenticatedActor actor, @PathVariable UUID taskId) {
        return taskDispatchService.getTaskDetail(actor, taskId);
    }

    @PostMapping("/{taskId}/feedback")
    public ResponseEntity<SubmitTaskFeedbackResponse> submitFeedback(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable UUID taskId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody SubmitTaskFeedbackRequest request,
            HttpServletRequest httpRequest) {
        SubmitTaskFeedbackResponse response =
                taskLifecycleServiceProvider
                        .getObject()
                        .submitFeedback(
                                actor,
                                taskId,
                                request,
                                idempotencyKey,
                                TraceIdFilter.resolveTraceId(httpRequest));
        HttpStatus status = response.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(response);
    }

    @PostMapping("/{taskId}/reviews")
    public ResponseEntity<ReviewTaskResponse> reviewTask(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable UUID taskId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ReviewTaskRequest request,
            HttpServletRequest httpRequest) {
        ReviewTaskResponse response =
                taskLifecycleServiceProvider
                        .getObject()
                        .reviewTask(
                                actor,
                                taskId,
                                request,
                                idempotencyKey,
                                TraceIdFilter.resolveTraceId(httpRequest));
        HttpStatus status = response.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(response);
    }

    @PostMapping("/{taskId}/cancellations")
    public ResponseEntity<ExecuteTaskCancellationResponse> cancelTask(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable UUID taskId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ExecuteTaskCancellationRequest request,
            HttpServletRequest httpRequest) {
        ExecuteTaskCancellationResponse response =
                taskLifecycleServiceProvider
                        .getObject()
                        .cancelTask(
                                actor,
                                taskId,
                                request,
                                idempotencyKey,
                                TraceIdFilter.resolveTraceId(httpRequest));
        HttpStatus status = response.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(response);
    }
}
