package com.campuswatch.module.incident.controller;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.security.CurrentActor;
import com.campuswatch.module.incident.controller.vo.TaskDetailResponse;
import com.campuswatch.module.incident.controller.vo.TaskListResponse;
import com.campuswatch.module.incident.service.TaskDispatchService;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/tasks")
public class TaskController {

    private final TaskDispatchService taskDispatchService;

    public TaskController(TaskDispatchService taskDispatchService) {
        this.taskDispatchService = taskDispatchService;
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
}
