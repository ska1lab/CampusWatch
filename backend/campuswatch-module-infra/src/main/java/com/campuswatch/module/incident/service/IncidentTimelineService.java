package com.campuswatch.module.incident.service;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.identity.service.IdentityAuthorizationService;
import com.campuswatch.module.incident.controller.vo.IncidentTimelineEntryVO;
import com.campuswatch.module.incident.controller.vo.IncidentTimelineResponse;
import com.campuswatch.module.incident.dal.IncidentMapper;
import com.campuswatch.module.incident.dal.dataobject.IncidentSummaryRow;
import com.campuswatch.module.tracking.dal.AuditFactMapper;
import com.campuswatch.module.tracking.dal.dataobject.AuditFactTimelineRow;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Campus-authorized chronological incident timeline query backed by committed audit_fact records.
 */
@Service
public class IncidentTimelineService {

    private final IncidentMapper incidentMapper;
    private final AuditFactMapper auditFactMapper;
    private final IdentityAuthorizationService authorizationService;
    private final ObjectMapper objectMapper;

    public IncidentTimelineService(
            IncidentMapper incidentMapper,
            AuditFactMapper auditFactMapper,
            IdentityAuthorizationService authorizationService,
            ObjectMapper objectMapper) {
        this.incidentMapper = incidentMapper;
        this.auditFactMapper = auditFactMapper;
        this.authorizationService = authorizationService;
        this.objectMapper = objectMapper;
    }

    public IncidentTimelineResponse getIncidentTimeline(
            AuthenticatedActor actor, UUID incidentId, int page, int size) {
        authorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        if (page < 1 || size < 1 || size > 200) {
            throw BizException.validationError("分页参数无效：page >= 1，size 须在 1–200 之间");
        }
        IncidentSummaryRow row = incidentMapper.selectSummaryById(incidentId);
        if (row == null || !actor.hasCampusGrant(row.getCampusId())) {
            throw BizException.notFound("事件不存在或不在当前管理校区范围内");
        }

        int offset = (page - 1) * size;
        List<AuditFactTimelineRow> facts =
                auditFactMapper.selectIncidentTimelinePage(incidentId, size, offset);
        long total = auditFactMapper.countIncidentTimeline(incidentId);

        List<IncidentTimelineEntryVO> items = facts.stream().map(this::toTimelineEntry).toList();
        return new IncidentTimelineResponse(
                row.getIncidentId(),
                row.getCampusId(),
                row.getCampusCode(),
                row.getCampusName(),
                row.getPhase(),
                row.getCurrentRisk(),
                row.getVersion() == null ? 1L : row.getVersion(),
                page,
                size,
                total,
                items);
    }

    private IncidentTimelineEntryVO toTimelineEntry(AuditFactTimelineRow row) {
        Map<String, Object> details = readDetails(row.getDetails());
        return new IncidentTimelineEntryVO(
                row.getFactId(),
                row.getDomain(),
                row.getKind(),
                row.getSourceId(),
                row.getSourceVersion() == null ? 1L : row.getSourceVersion(),
                row.getOrdinal() == null ? 1 : row.getOrdinal(),
                row.getActorId(),
                row.getActorLogin(),
                row.getActorName(),
                DateTimeFormatter.ISO_INSTANT.format(row.getOccurredAt()),
                row.getFromState(),
                row.getToState(),
                row.getTaskId(),
                row.getConfirmationId(),
                row.getVisibility(),
                describeFact(row.getKind(), row.getToState(), details),
                details);
    }

    private static String describeFact(String kind, String toState, Map<String, Object> details) {
        if (kind == null) {
            return "业务事件记录";
        }
        return switch (kind) {
            case "INCIDENT_ACCEPTED" -> "受理上报并新建事件";
            case "REPORT_MERGED_INTO_INCIDENT" -> "归并现场上报至本事件";
            case "INCIDENT_PRIMARY_WARNING_UPDATED" -> "核定/更新事件主预警";
            case "RISK_DECIDED" -> "人工确认初始风险定级（" + valueOrEmpty(toState) + "）";
            case "RISK_ADJUSTED" -> "人工确认调整风险等级（" + valueOrEmpty(toState) + "）";
            case "INCIDENT_TASKS_DISPATCHED" ->
                    "人工确认整批派发/调度任务（" + details.getOrDefault("taskCount", "") + " 项）";
            case "TASK_DISPATCHED" ->
                    details.containsKey("replacesTaskId")
                            ? "派发同事项接替任务：" + details.getOrDefault("title", "")
                            : "派发正式任务：" + details.getOrDefault("title", "");
            case "TASK_REASSIGNED" ->
                    "确认改派任务负责人：" + details.getOrDefault("title", "");
            case "TASK_PROGRESS_REPORTED" -> "处置员提交阶段进度反馈";
            case "TASK_RESULT_SUBMITTED" -> "处置员提交任务最终结果（待验收）";
            case "TASK_ACCEPTED" -> "管理员验收通过任务";
            case "TASK_RETURNED" -> "管理员退回任务要求补充";
            case "TASK_CANCELLED" -> "人工确认撤销任务";
            case "REQUIREMENT_WAIVED" -> "人工确认豁免必办事项";
            case "INCIDENT_CLOSED" ->
                    "ZERO_TASK".equals(details.get("mode"))
                            ? "人工确认事件结案（零任务结案）"
                            : "人工确认事件结案（正常结案）";
            case "ACTION_DRAFT_DISMISSED" -> "管理员驳回行动草案";
            default -> kind;
        };
    }

    private static String valueOrEmpty(String s) {
        return s == null ? "" : s;
    }

    private Map<String, Object> readDetails(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception ex) {
            return Map.of();
        }
    }
}
