package com.campuswatch.module.incident.service;

import com.campuswatch.module.confirmation.service.ClosureReadinessSnapshot;
import com.campuswatch.module.confirmation.service.TaskAndClosureTargetLookupPort;
import com.campuswatch.module.confirmation.service.TaskTargetSnapshot;
import com.campuswatch.module.incident.controller.vo.IncidentClosureReadinessVO;
import com.campuswatch.module.incident.dal.IncidentMapper;
import com.campuswatch.module.incident.dal.IncidentRequirementMapper;
import com.campuswatch.module.incident.dal.IncidentTaskMapper;
import com.campuswatch.module.incident.dal.dataobject.IncidentDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentRequirementDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentTaskDO;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Bridges confirmation domain lookups for task reassignment/replacement, cancellation/waiver, and
 * incident closure readiness to the incident domain tables.
 */
@Component
public class TaskAndClosureTargetLookupAdapter implements TaskAndClosureTargetLookupPort {

    private final IncidentMapper incidentMapper;
    private final IncidentRequirementMapper requirementMapper;
    private final IncidentTaskMapper taskMapper;

    public TaskAndClosureTargetLookupAdapter(
            IncidentMapper incidentMapper,
            IncidentRequirementMapper requirementMapper,
            IncidentTaskMapper taskMapper) {
        this.incidentMapper = incidentMapper;
        this.requirementMapper = requirementMapper;
        this.taskMapper = taskMapper;
    }

    @Override
    public Optional<TaskTargetSnapshot> findTaskTarget(UUID taskId) {
        if (taskId == null) {
            return Optional.empty();
        }
        IncidentTaskDO task = taskMapper.selectById(taskId);
        if (task == null) {
            return Optional.empty();
        }
        IncidentDO incident = incidentMapper.selectById(task.getIncidentId());
        IncidentRequirementDO req = requirementMapper.selectById(task.getRequirementId());
        if (incident == null || req == null) {
            return Optional.empty();
        }
        return Optional.of(
                new TaskTargetSnapshot(
                        task.getId(),
                        incident.getId(),
                        incident.getCampusId(),
                        incident.getPhase(),
                        incident.getVersion() == null ? 1L : incident.getVersion(),
                        req.getId(),
                        req.getDescription(),
                        Boolean.TRUE.equals(req.getRequired()),
                        req.getWaivedAt() != null,
                        task.getTitle(),
                        task.getStatus(),
                        task.getCurrentAssigneeId(),
                        task.getVersion() == null ? 1L : task.getVersion()));
    }

    @Override
    public Optional<ClosureReadinessSnapshot> evaluateClosureReadiness(UUID incidentId) {
        if (incidentId == null) {
            return Optional.empty();
        }
        IncidentDO incident = incidentMapper.selectById(incidentId);
        if (incident == null) {
            return Optional.empty();
        }
        List<IncidentRequirementDO> reqs = requirementMapper.selectByIncidentId(incidentId);
        List<IncidentTaskDO> tasks = taskMapper.selectByIncidentId(incidentId);
        IncidentClosureReadinessVO vo = computeReadiness(incident, reqs, tasks);
        return Optional.of(
                new ClosureReadinessSnapshot(
                        incident.getId(),
                        incident.getCampusId(),
                        incident.getPhase(),
                        incident.getVersion() == null ? 1L : incident.getVersion(),
                        vo.canCloseNormal(),
                        vo.canCloseZeroTask(),
                        vo.normalBlockingReasons(),
                        vo.zeroTaskBlockingReasons()));
    }

    public static IncidentClosureReadinessVO computeReadiness(
            IncidentDO incident,
            List<IncidentRequirementDO> requirements,
            List<IncidentTaskDO> tasks) {
        int totalTasks = tasks.size();
        int acceptedTasks = 0;
        int cancelledTasks = 0;
        int openTasks = 0;

        Map<UUID, Boolean> requirementHasAcceptedTask = new HashMap<>();
        List<IncidentTaskDO> openTaskList = new ArrayList<>();
        for (IncidentTaskDO task : tasks) {
            if ("ACCEPTED".equals(task.getStatus())) {
                acceptedTasks++;
                if (incident.getId().equals(task.getIncidentId())) {
                    requirementHasAcceptedTask.put(task.getRequirementId(), true);
                }
            } else if ("CANCELLED".equals(task.getStatus())) {
                cancelledTasks++;
            } else {
                openTasks++;
                openTaskList.add(task);
            }
        }

        int requiredCount = 0;
        int satisfiedRequiredCount = 0;
        int waivedRequiredCount = 0;
        List<String> normalBlocking = new ArrayList<>();
        List<String> zeroTaskBlocking = new ArrayList<>();

        if ("CLOSED".equals(incident.getPhase())) {
            normalBlocking.add("事件已结案");
            zeroTaskBlocking.add("事件已结案");
        }

        if (totalTasks == 0) {
            normalBlocking.add("从未派发过正式任务的事件请使用零任务结案（ZERO_TASK）");
        } else {
            zeroTaskBlocking.add("事件已派发过 " + totalTasks + " 项正式任务，不能使用零任务结案（ZERO_TASK）");
        }
        if (!"ACCEPTED".equals(incident.getPhase()) && !"CLOSED".equals(incident.getPhase())) {
            if (zeroTaskBlocking.isEmpty()) {
                zeroTaskBlocking.add("仅处于已受理（ACCEPTED）且从未派发任务的事件可使用零任务结案");
            }
        }

        for (IncidentRequirementDO req : requirements) {
            if (Boolean.TRUE.equals(req.getRequired())) {
                requiredCount++;
                if (req.getWaivedAt() != null) {
                    waivedRequiredCount++;
                } else if (Boolean.TRUE.equals(requirementHasAcceptedTask.get(req.getId()))) {
                    satisfiedRequiredCount++;
                } else {
                    normalBlocking.add("必办事项「" + req.getDescription() + "」尚未验收通过");
                }
            }
        }

        if (openTasks > 0) {
            String openNames =
                    openTaskList.stream()
                            .limit(3)
                            .map(t -> t.getTitle() + "(" + t.getStatus() + ")")
                            .reduce((a, b) -> a + "、" + b)
                            .orElse("");
            normalBlocking.add("存在 " + openTasks + " 项仍在办任务未进入终态：" + openNames);
        }

        return new IncidentClosureReadinessVO(
                normalBlocking.isEmpty(),
                zeroTaskBlocking.isEmpty(),
                List.copyOf(normalBlocking),
                List.copyOf(zeroTaskBlocking),
                totalTasks,
                acceptedTasks,
                cancelledTasks,
                openTasks,
                requiredCount,
                satisfiedRequiredCount,
                waivedRequiredCount);
    }
}
