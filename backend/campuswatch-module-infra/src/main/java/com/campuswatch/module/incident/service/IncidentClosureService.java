package com.campuswatch.module.incident.service;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.common.security.TokenDigester;
import com.campuswatch.module.confirmation.controller.vo.CloseIncidentDraftPayloadVO;
import com.campuswatch.module.confirmation.controller.vo.ClosureEvidenceRefVO;
import com.campuswatch.module.confirmation.service.ActionDraftService;
import com.campuswatch.module.confirmation.service.CloseIncidentConfirmationExecutionContext;
import com.campuswatch.module.identity.service.IdentityAuthorizationService;
import com.campuswatch.module.incident.controller.vo.ExecuteIncidentClosureRequest;
import com.campuswatch.module.incident.controller.vo.ExecuteIncidentClosureResponse;
import com.campuswatch.module.incident.controller.vo.IncidentClosureReadinessVO;
import com.campuswatch.module.incident.controller.vo.IncidentClosureVO;
import com.campuswatch.module.incident.controller.vo.IncidentRequirementVO;
import com.campuswatch.module.incident.controller.vo.IncidentSummaryVO;
import com.campuswatch.module.incident.controller.vo.ReportAttachmentVO;
import com.campuswatch.module.incident.controller.vo.TaskSummaryVO;
import com.campuswatch.module.incident.dal.IncidentClosureMapper;
import com.campuswatch.module.incident.dal.IncidentMapper;
import com.campuswatch.module.incident.dal.IncidentRequirementMapper;
import com.campuswatch.module.incident.dal.IncidentTaskMapper;
import com.campuswatch.module.incident.dal.dataobject.IncidentClosureDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentClosureRow;
import com.campuswatch.module.incident.dal.dataobject.IncidentDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentRequirementDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentRequirementRow;
import com.campuswatch.module.incident.dal.dataobject.IncidentSummaryRow;
import com.campuswatch.module.incident.dal.dataobject.IncidentTaskDO;
import com.campuswatch.module.incident.dal.dataobject.TaskViewRow;
import com.campuswatch.module.tracking.service.AuditTrailService;
import com.campuswatch.module.tracking.service.CommandReceiptRecord;
import com.campuswatch.module.tracking.service.CommandReceiptService;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Deterministic application service for human-confirmed incident closure (NORMAL and ZERO_TASK)
 * and incident closure readiness / task-requirement detail assembly.
 */
@Service
public class IncidentClosureService {

    public static final String OP_CLOSE_INCIDENT = "CLOSE_INCIDENT";

    private final IncidentMapper incidentMapper;
    private final IncidentRequirementMapper requirementMapper;
    private final IncidentTaskMapper taskMapper;
    private final IncidentClosureMapper closureMapper;
    private final ActionDraftService actionDraftService;
    private final IdentityAuthorizationService authorizationService;
    private final CommandReceiptService commandReceiptService;
    private final AuditTrailService auditTrailService;
    private final TransactionOperations transactionOperations;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public IncidentClosureService(
            IncidentMapper incidentMapper,
            IncidentRequirementMapper requirementMapper,
            IncidentTaskMapper taskMapper,
            IncidentClosureMapper closureMapper,
            ActionDraftService actionDraftService,
            IdentityAuthorizationService authorizationService,
            CommandReceiptService commandReceiptService,
            AuditTrailService auditTrailService,
            TransactionOperations transactionOperations,
            ObjectMapper objectMapper,
            Clock clock) {
        this.incidentMapper = incidentMapper;
        this.requirementMapper = requirementMapper;
        this.taskMapper = taskMapper;
        this.closureMapper = closureMapper;
        this.actionDraftService = actionDraftService;
        this.authorizationService = authorizationService;
        this.commandReceiptService = commandReceiptService;
        this.auditTrailService = auditTrailService;
        this.transactionOperations = transactionOperations;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public record IncidentClosureEnrichment(
            List<IncidentRequirementVO> requirements,
            List<TaskSummaryVO> tasks,
            IncidentClosureVO closure,
            IncidentClosureReadinessVO closureReadiness) {}

    public IncidentClosureEnrichment buildEnrichment(UUID incidentId) {
        IncidentDO incident = incidentMapper.selectById(incidentId);
        if (incident == null) {
            return new IncidentClosureEnrichment(List.of(), List.of(), null, null);
        }
        List<IncidentRequirementDO> reqDOs = requirementMapper.selectByIncidentId(incidentId);
        List<IncidentRequirementRow> reqRows = requirementMapper.selectRowsByIncidentId(incidentId);
        List<IncidentTaskDO> taskDOs = taskMapper.selectByIncidentId(incidentId);
        List<TaskViewRow> taskViews = taskMapper.selectTaskViewsByIncidentId(incidentId);

        List<IncidentRequirementVO> requirementVos =
                reqRows.stream()
                        .map(r -> TaskLifecycleService.toRequirementVo(r, taskViews))
                        .toList();
        List<TaskSummaryVO> taskVos =
                taskViews.stream().map(TaskDispatchService::toTaskSummary).toList();
        IncidentClosureRow closureRow = closureMapper.selectRowByIncidentId(incidentId);
        IncidentClosureVO closureVo = closureRow == null ? null : toClosureVo(closureRow);
        IncidentClosureReadinessVO readiness =
                TaskAndClosureTargetLookupAdapter.computeReadiness(incident, reqDOs, taskDOs);

        return new IncidentClosureEnrichment(requirementVos, taskVos, closureVo, readiness);
    }

    public ExecuteIncidentClosureResponse executeClosure(
            AuthenticatedActor actor,
            UUID incidentId,
            ExecuteIncidentClosureRequest request,
            String idempotencyKey,
            String traceId) {
        authorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        String normalizedKey = requireIdempotencyKey(idempotencyKey);
        String requestDigest =
                computeClosureDigest(
                        incidentId, request.confirmationId(), request.expectedIncidentVersion());

        try {
            return transactionOperations.execute(
                    status ->
                            executeClosureInTransaction(
                                    actor,
                                    incidentId,
                                    request,
                                    normalizedKey,
                                    requestDigest,
                                    traceId));
        } catch (DataIntegrityViolationException ex) {
            return handleConcurrentClosureConflict(
                    actor, incidentId, request, normalizedKey, requestDigest, traceId);
        }
    }

    private ExecuteIncidentClosureResponse executeClosureInTransaction(
            AuthenticatedActor actor,
            UUID incidentId,
            ExecuteIncidentClosureRequest request,
            String idempotencyKey,
            String requestDigest,
            String traceId) {
        // Strict global lock order: incident -> action_confirmation
        IncidentDO incident = incidentMapper.selectByIdForUpdate(incidentId);
        if (incident == null || !actor.hasCampusGrant(incident.getCampusId())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident == null ? null : incident.getCampusId(),
                    OP_CLOSE_INCIDENT,
                    incidentId,
                    request.confirmationId(),
                    "REJECTED",
                    ErrorCode.NOT_FOUND);
            throw BizException.notFound("事件不存在或不在当前管理校区范围内");
        }

        Optional<CommandReceiptRecord> existingByKey =
                commandReceiptService.findByActorOperationAndKey(
                        actor.accountId(), OP_CLOSE_INCIDENT, idempotencyKey);
        if (existingByKey.isPresent()) {
            CommandReceiptRecord receipt = existingByKey.get();
            if (!requestDigest.equals(receipt.requestDigest())) {
                auditTrailService.recordAttempt(
                        traceId,
                        actor.accountId(),
                        incident.getCampusId(),
                        OP_CLOSE_INCIDENT,
                        incidentId,
                        request.confirmationId(),
                        "REJECTED",
                        ErrorCode.IDEMPOTENCY_CONFLICT);
                throw BizException.conflict(
                        ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的事件结案请求");
            }
            return buildReplayedClosureResponse(incidentId, receipt);
        }

        Optional<CloseIncidentConfirmationExecutionContext> confOpt =
                actionDraftService.lockCloseIncidentConfirmationForExecution(
                        request.confirmationId());
        if (confOpt.isEmpty()) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_CLOSE_INCIDENT,
                    incidentId,
                    request.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(ErrorCode.STALE_CONFIRMATION, "确认凭据不存在或类型不匹配");
        }

        CloseIncidentConfirmationExecutionContext conf = confOpt.get();
        Optional<CommandReceiptRecord> existingByConf =
                commandReceiptService.findByConfirmationId(conf.confirmationId());
        if (existingByConf.isPresent()) {
            CommandReceiptRecord receipt = existingByConf.get();
            if (receipt.actorId().equals(actor.accountId())
                    && requestDigest.equals(receipt.requestDigest())) {
                return buildReplayedClosureResponse(incidentId, receipt);
            }
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_CLOSE_INCIDENT,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(ErrorCode.STALE_CONFIRMATION, "该确认凭据已被其他结案执行消耗");
        }

        if (!conf.actorId().equals(actor.accountId())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_CLOSE_INCIDENT,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.FORBIDDEN);
            throw BizException.forbidden("不能使用其他管理员的确认凭据执行事件结案");
        }

        if (!ActionDraftService.ACTION_CLOSE_INCIDENT.equals(conf.actionType())
                || !conf.targetIncidentId().equals(incidentId)) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_CLOSE_INCIDENT,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(ErrorCode.STALE_CONFIRMATION, "确认凭据与目标事件或动作类型不匹配");
        }

        if ("CLOSED".equals(incident.getPhase())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_CLOSE_INCIDENT,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "事件已结案，不可重复结案");
        }

        if (conf.confirmedRevisionNo() != conf.currentDraftRevisionNo()
                || ActionDraftService.STATUS_DISMISSED.equals(conf.draftStatus())
                || actionDraftService.hasInvalidCriticalCitations(
                        conf.draftId(), conf.confirmedRevisionNo())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_CLOSE_INCIDENT,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(ErrorCode.STALE_CONFIRMATION, "结案草案已修订、驳回或关键依据已失效，请重新确认");
        }

        if (conf.expectedIncidentVersion() != request.expectedIncidentVersion()
                || !request.expectedIncidentVersion().equals(incident.getVersion())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_CLOSE_INCIDENT,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(
                    ErrorCode.STALE_CONFIRMATION,
                    "确认后事件状态或版本已发生变化（当前版本 " + incident.getVersion() + "），请刷新事件详情并重新核对确认");
        }

        CloseIncidentDraftPayloadVO payload = conf.snapshot().payload();
        List<IncidentRequirementDO> reqs = requirementMapper.selectByIncidentId(incidentId);
        List<IncidentTaskDO> tasks = taskMapper.selectByIncidentId(incidentId);
        IncidentClosureReadinessVO readiness =
                TaskAndClosureTargetLookupAdapter.computeReadiness(incident, reqs, tasks);

        if ("ZERO_TASK".equals(payload.mode())) {
            if (!readiness.canCloseZeroTask()) {
                auditTrailService.recordAttempt(
                        traceId,
                        actor.accountId(),
                        incident.getCampusId(),
                        OP_CLOSE_INCIDENT,
                        incidentId,
                        conf.confirmationId(),
                        "REJECTED",
                        ErrorCode.CLOSURE_PRECONDITION_FAILED);
                throw BizException.conflict(
                        ErrorCode.CLOSURE_PRECONDITION_FAILED,
                        "尚不满足零任务结案条件："
                                + String.join("；", readiness.zeroTaskBlockingReasons()));
            }
        } else {
            if (!readiness.canCloseNormal()) {
                auditTrailService.recordAttempt(
                        traceId,
                        actor.accountId(),
                        incident.getCampusId(),
                        OP_CLOSE_INCIDENT,
                        incidentId,
                        conf.confirmationId(),
                        "REJECTED",
                        ErrorCode.CLOSURE_PRECONDITION_FAILED);
                throw BizException.conflict(
                        ErrorCode.CLOSURE_PRECONDITION_FAILED,
                        "尚不满足正常结案条件：" + String.join("；", readiness.normalBlockingReasons()));
            }
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        String previousPhase = incident.getPhase();
        long nextVersion = incident.getVersion() + 1L;

        int updated = incidentMapper.transitionPhase(incidentId, incident.getVersion(), "CLOSED", now);
        if (updated != 1) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "事件并发状态冲突，请刷新后重试");
        }

        IncidentClosureDO closureDO = new IncidentClosureDO();
        closureDO.setIncidentId(incidentId);
        closureDO.setMode(payload.mode());
        closureDO.setVerifiedEvidenceRefs(
                writeJson(
                        payload.verifiedEvidenceRefs() == null
                                ? List.of()
                                : payload.verifiedEvidenceRefs()));
        closureDO.setConclusion(payload.conclusion());
        closureDO.setNoTaskReason(payload.noTaskReason());
        closureDO.setConfirmationId(conf.confirmationId());
        closureDO.setClosedBy(actor.accountId());
        closureDO.setClosedAt(now);
        closureDO.setFactCutoff(now);
        closureMapper.insertClosure(closureDO);

        if (payload.attachmentIds() != null) {
            for (UUID assetId : payload.attachmentIds()) {
                closureMapper.insertAttachmentIgnoreDuplicate(incidentId, assetId, now);
            }
        }

        Map<String, Object> auditDetails = new LinkedHashMap<>();
        auditDetails.put("mode", payload.mode());
        auditDetails.put("conclusion", payload.conclusion());
        if (payload.noTaskReason() != null) {
            auditDetails.put("noTaskReason", payload.noTaskReason());
        }
        auditDetails.put(
                "evidenceCount",
                (payload.verifiedEvidenceRefs() == null ? 0 : payload.verifiedEvidenceRefs().size())
                        + (payload.attachmentIds() == null ? 0 : payload.attachmentIds().size()));
        auditTrailService.recordFact(
                "INCIDENT",
                incidentId,
                nextVersion,
                1,
                "INCIDENT_CLOSED",
                incident.getCampusId(),
                actor.accountId(),
                now,
                previousPhase,
                "CLOSED",
                incidentId,
                null,
                conf.confirmationId(),
                "ADMIN",
                writeJson(auditDetails));

        actionDraftService.markDraftExecuted(conf.draftId(), now);

        Map<String, Object> receiptSummary = new LinkedHashMap<>();
        receiptSummary.put("incidentId", incidentId.toString());
        receiptSummary.put("mode", payload.mode());
        receiptSummary.put("incidentVersion", nextVersion);
        receiptSummary.put("closedAt", formatUtc(now));
        CommandReceiptRecord receipt =
                commandReceiptService.recordReceipt(
                        actor.accountId(),
                        OP_CLOSE_INCIDENT,
                        idempotencyKey,
                        requestDigest,
                        conf.confirmationId(),
                        incidentId,
                        writeJson(receiptSummary),
                        now);

        IncidentClosureRow closureRow = closureMapper.selectRowByIncidentId(incidentId);
        IncidentSummaryRow summaryRow = incidentMapper.selectSummaryById(incidentId);
        return new ExecuteIncidentClosureResponse(
                false,
                receipt.receiptId(),
                conf.confirmationId(),
                toClosureVo(closureRow),
                IncidentService.toIncidentSummary(summaryRow));
    }

    private ExecuteIncidentClosureResponse handleConcurrentClosureConflict(
            AuthenticatedActor actor,
            UUID incidentId,
            ExecuteIncidentClosureRequest request,
            String idempotencyKey,
            String requestDigest,
            String traceId) {
        Optional<CommandReceiptRecord> byKey =
                commandReceiptService.findByActorOperationAndKey(
                        actor.accountId(), OP_CLOSE_INCIDENT, idempotencyKey);
        if (byKey.isPresent()) {
            if (!requestDigest.equals(byKey.get().requestDigest())) {
                throw BizException.conflict(
                        ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的事件结案请求");
            }
            return buildReplayedClosureResponse(incidentId, byKey.get());
        }
        Optional<CommandReceiptRecord> byConf =
                commandReceiptService.findByConfirmationId(request.confirmationId());
        if (byConf.isPresent()
                && byConf.get().actorId().equals(actor.accountId())
                && requestDigest.equals(byConf.get().requestDigest())) {
            return buildReplayedClosureResponse(incidentId, byConf.get());
        }
        auditTrailService.recordAttempt(
                traceId,
                actor.accountId(),
                null,
                OP_CLOSE_INCIDENT,
                incidentId,
                request.confirmationId(),
                "REJECTED",
                ErrorCode.VERSION_CONFLICT);
        throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "并发事件结案冲突，请刷新事件详情后核对");
    }

    private ExecuteIncidentClosureResponse buildReplayedClosureResponse(
            UUID incidentId, CommandReceiptRecord receipt) {
        IncidentClosureRow closureRow = closureMapper.selectRowByIncidentId(incidentId);
        IncidentSummaryRow summaryRow = incidentMapper.selectSummaryById(incidentId);
        if (closureRow == null || summaryRow == null) {
            throw new IllegalStateException("Committed incident closure not found: " + incidentId);
        }
        return new ExecuteIncidentClosureResponse(
                true,
                receipt.receiptId(),
                receipt.confirmationId(),
                toClosureVo(closureRow),
                IncidentService.toIncidentSummary(summaryRow));
    }

    private IncidentClosureVO toClosureVo(IncidentClosureRow row) {
        List<ReportAttachmentVO> attachments =
                closureMapper.selectAttachmentsByIncidentId(row.getIncidentId()).stream()
                        .map(ReportService::toAttachmentVo)
                        .toList();
        return new IncidentClosureVO(
                row.getIncidentId(),
                row.getMode(),
                row.getConclusion(),
                row.getNoTaskReason(),
                readEvidenceRefs(row.getVerifiedEvidenceRefs()),
                attachments,
                row.getConfirmationId(),
                row.getClosedBy(),
                row.getClosedByName(),
                formatUtc(row.getClosedAt()),
                formatUtc(row.getFactCutoff()));
    }

    private static String requireIdempotencyKey(String raw) {
        if (raw == null || raw.isBlank()) {
            throw BizException.validationError("事件结案必须提供非空的 Idempotency-Key 请求头");
        }
        String trimmed = raw.trim();
        if (trimmed.length() > 128) {
            throw BizException.validationError("Idempotency-Key 长度不能超过 128 字符");
        }
        return trimmed;
    }

    private static String computeClosureDigest(
            UUID incidentId, UUID confirmationId, Long expectedIncidentVersion) {
        return TokenDigester.sha256Hex(
                "CLOSE_INCIDENT:v1|"
                        + incidentId
                        + "|"
                        + confirmationId
                        + "|"
                        + expectedIncidentVersion);
    }

    private List<ClosureEvidenceRefVO> readEvidenceRefs(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<ClosureEvidenceRefVO>>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize JSON", ex);
        }
    }

    private static String formatUtc(Instant instant) {
        return DateTimeFormatter.ISO_INSTANT.format(instant);
    }
}
