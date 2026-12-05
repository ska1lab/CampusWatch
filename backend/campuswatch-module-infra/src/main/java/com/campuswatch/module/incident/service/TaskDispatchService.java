package com.campuswatch.module.incident.service;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.common.security.TokenDigester;
import com.campuswatch.module.confirmation.controller.vo.DraftCitationVO;
import com.campuswatch.module.confirmation.controller.vo.ReviewedTaskDispatchItemVO;
import com.campuswatch.module.confirmation.controller.vo.ReviewedTaskDispatchSnapshotVO;
import com.campuswatch.module.confirmation.service.ActionDraftService;
import com.campuswatch.module.confirmation.service.TaskDispatchConfirmationExecutionContext;
import com.campuswatch.module.identity.service.CampusDirectoryService;
import com.campuswatch.module.identity.service.CampusDirectoryService.AccountEligibilitySnapshot;
import com.campuswatch.module.identity.service.IdentityAuthorizationService;
import com.campuswatch.module.incident.controller.vo.ExecuteTaskDispatchRequest;
import com.campuswatch.module.incident.controller.vo.ExecuteTaskDispatchResponse;
import com.campuswatch.module.incident.controller.vo.ReportAttachmentVO;
import com.campuswatch.module.incident.controller.vo.TaskBasisCitationVO;
import com.campuswatch.module.incident.controller.vo.TaskDetailResponse;
import com.campuswatch.module.incident.controller.vo.TaskIncidentSummaryVO;
import com.campuswatch.module.incident.controller.vo.TaskListResponse;
import com.campuswatch.module.incident.controller.vo.TaskSummaryVO;
import com.campuswatch.module.incident.dal.IncidentMapper;
import com.campuswatch.module.incident.dal.IncidentRequirementMapper;
import com.campuswatch.module.incident.dal.IncidentTaskMapper;
import com.campuswatch.module.incident.dal.ReportAttachmentMapper;
import com.campuswatch.module.incident.dal.dataobject.IncidentDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentRequirementDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentTaskDO;
import com.campuswatch.module.incident.dal.dataobject.TaskViewRow;
import com.campuswatch.module.tracking.service.AuditTrailService;
import com.campuswatch.module.tracking.service.CommandReceiptRecord;
import com.campuswatch.module.tracking.service.CommandReceiptService;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;
import tools.jackson.databind.ObjectMapper;

/**
 * Deterministic application service for human-confirmed batch task dispatch and role-scoped task
 * queries. Enforces whole-batch atomicity, risk-grading precondition, live responder eligibility,
 * critical-clause validity, and idempotent command receipts.
 */
@Service
public class TaskDispatchService {

    public static final String OP_DISPATCH_TASKS = "DISPATCH_INCIDENT_TASKS";
    public static final String STATUS_ASSIGNED = "ASSIGNED";

    private static final Set<String> VALID_TASK_STATUSES =
            Set.of("ASSIGNED", "IN_PROGRESS", "SUBMITTED", "ACCEPTED", "CANCELLED");

    private final IncidentMapper incidentMapper;
    private final IncidentRequirementMapper requirementMapper;
    private final IncidentTaskMapper taskMapper;
    private final ReportAttachmentMapper attachmentMapper;
    private final ActionDraftService actionDraftService;
    private final CampusDirectoryService campusDirectoryService;
    private final IdentityAuthorizationService authorizationService;
    private final CommandReceiptService commandReceiptService;
    private final AuditTrailService auditTrailService;
    private final TransactionOperations transactionOperations;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public TaskDispatchService(
            IncidentMapper incidentMapper,
            IncidentRequirementMapper requirementMapper,
            IncidentTaskMapper taskMapper,
            ReportAttachmentMapper attachmentMapper,
            ActionDraftService actionDraftService,
            CampusDirectoryService campusDirectoryService,
            IdentityAuthorizationService authorizationService,
            CommandReceiptService commandReceiptService,
            AuditTrailService auditTrailService,
            TransactionOperations transactionOperations,
            ObjectMapper objectMapper,
            Clock clock) {
        this.incidentMapper = incidentMapper;
        this.requirementMapper = requirementMapper;
        this.taskMapper = taskMapper;
        this.attachmentMapper = attachmentMapper;
        this.actionDraftService = actionDraftService;
        this.campusDirectoryService = campusDirectoryService;
        this.authorizationService = authorizationService;
        this.commandReceiptService = commandReceiptService;
        this.auditTrailService = auditTrailService;
        this.transactionOperations = transactionOperations;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public ExecuteTaskDispatchResponse executeDispatch(
            AuthenticatedActor actor,
            UUID incidentId,
            ExecuteTaskDispatchRequest request,
            String idempotencyKey,
            String traceId) {
        authorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        String normalizedKey = requireIdempotencyKey(idempotencyKey);
        String requestDigest =
                computeDispatchDigest(
                        incidentId, request.confirmationId(), request.expectedIncidentVersion());

        try {
            return transactionOperations.execute(
                    status ->
                            executeDispatchInTransaction(
                                    actor,
                                    incidentId,
                                    request,
                                    normalizedKey,
                                    requestDigest,
                                    traceId));
        } catch (DataIntegrityViolationException ex) {
            return handleConcurrentIntegrityConflict(
                    actor, incidentId, request, normalizedKey, requestDigest, traceId);
        }
    }

    private ExecuteTaskDispatchResponse executeDispatchInTransaction(
            AuthenticatedActor actor,
            UUID incidentId,
            ExecuteTaskDispatchRequest request,
            String idempotencyKey,
            String requestDigest,
            String traceId) {
        // Lock incident first, then confirmation (consistent lock order with risk decisions).
        IncidentDO incident = incidentMapper.selectByIdForUpdate(incidentId);
        if (incident == null || !actor.hasCampusGrant(incident.getCampusId())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident == null ? null : incident.getCampusId(),
                    OP_DISPATCH_TASKS,
                    incidentId,
                    request.confirmationId(),
                    "REJECTED",
                    ErrorCode.NOT_FOUND);
            throw BizException.notFound("事件不存在或不在当前管理校区范围内");
        }

        Optional<TaskDispatchConfirmationExecutionContext> confOpt =
                actionDraftService.lockTaskDispatchConfirmationForExecution(
                        request.confirmationId());

        Optional<CommandReceiptRecord> existingByKey =
                commandReceiptService.findByActorOperationAndKey(
                        actor.accountId(), OP_DISPATCH_TASKS, idempotencyKey);
        if (existingByKey.isPresent()) {
            CommandReceiptRecord receipt = existingByKey.get();
            if (!requestDigest.equals(receipt.requestDigest())) {
                auditTrailService.recordAttempt(
                        traceId,
                        actor.accountId(),
                        incident.getCampusId(),
                        OP_DISPATCH_TASKS,
                        incidentId,
                        request.confirmationId(),
                        "REJECTED",
                        ErrorCode.IDEMPOTENCY_CONFLICT);
                throw BizException.conflict(
                        ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的任务派发请求");
            }
            return buildReplayedResponse(incident, receipt);
        }

        if (confOpt.isEmpty()) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_DISPATCH_TASKS,
                    incidentId,
                    request.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(ErrorCode.STALE_CONFIRMATION, "确认凭据不存在或类型不匹配");
        }

        TaskDispatchConfirmationExecutionContext conf = confOpt.get();
        Optional<CommandReceiptRecord> existingByConf =
                commandReceiptService.findByConfirmationId(conf.confirmationId());
        if (existingByConf.isPresent()) {
            CommandReceiptRecord receipt = existingByConf.get();
            if (receipt.actorId().equals(actor.accountId())
                    && requestDigest.equals(receipt.requestDigest())) {
                return buildReplayedResponse(incident, receipt);
            }
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_DISPATCH_TASKS,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(ErrorCode.STALE_CONFIRMATION, "该确认凭据已被其他任务派发执行消耗");
        }

        if (!conf.actorId().equals(actor.accountId())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_DISPATCH_TASKS,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.FORBIDDEN);
            throw BizException.forbidden("不能使用其他管理员的确认凭据执行任务派发");
        }

        if (!ActionDraftService.ACTION_DISPATCH_TASKS.equals(conf.actionType())
                || !conf.targetIncidentId().equals(incidentId)) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_DISPATCH_TASKS,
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
                    OP_DISPATCH_TASKS,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "事件已结案，不可再派发协同任务");
        }

        if (incident.getCurrentRisk() == null || incident.getCurrentRisk().isBlank()) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_DISPATCH_TASKS,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.INCIDENT_NOT_GRADED);
            throw BizException.conflict(
                    ErrorCode.INCIDENT_NOT_GRADED, "事件尚未完成人工风险定级，不可派发正式协同任务");
        }

        if (conf.confirmedRevisionNo() != conf.currentDraftRevisionNo()
                || ActionDraftService.STATUS_DISMISSED.equals(conf.draftStatus())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_DISPATCH_TASKS,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(ErrorCode.STALE_CONFIRMATION, "任务派发草案已被修订或驳回，请重新确认");
        }

        if (conf.expectedTargetVersion() != request.expectedIncidentVersion()
                || !request.expectedIncidentVersion().equals(incident.getVersion())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_DISPATCH_TASKS,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(
                    ErrorCode.STALE_CONFIRMATION,
                    "确认后事件状态或版本已发生变化（当前版本 " + incident.getVersion() + "），请刷新事件详情并重新核对确认");
        }

        if (actionDraftService.hasInvalidCriticalCitations(
                conf.draftId(), conf.confirmedRevisionNo())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_DISPATCH_TASKS,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(
                    ErrorCode.STALE_CONFIRMATION,
                    "确认凭据依赖的关键条款已失效或发生实质变更，请重新检索现行预案、修订草案并重新确认");
        }

        ReviewedTaskDispatchSnapshotVO snapshot = conf.snapshot();
        if (snapshot.selectedItems() == null || snapshot.selectedItems().isEmpty()) {
            throw BizException.conflict(ErrorCode.STALE_CONFIRMATION, "确认凭据中不包含可执行的勾选任务项");
        }

        // Re-verify live eligibility for EVERY selected item before writing anything.
        List<String> failedItems = new ArrayList<>();
        for (ReviewedTaskDispatchItemVO item : snapshot.selectedItems()) {
            Optional<AccountEligibilitySnapshot> accOpt =
                    campusDirectoryService.findAccountEligibility(item.assigneeId());
            if (accOpt.isEmpty()
                    || !accOpt.get().active()
                    || !ActorRole.RESPONDER.name().equals(accOpt.get().role())
                    || !incident.getCampusId().equals(accOpt.get().homeCampusId())) {
                String label =
                        accOpt.map(AccountEligibilitySnapshot::login).orElse(item.assigneeLogin());
                failedItems.add(item.itemId() + ": " + label + " 不属于当前校区或已停用");
            }
        }
        if (!failedItems.isEmpty()) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_DISPATCH_TASKS,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.RESPONDER_INELIGIBLE);
            throw BizException.conflict(
                    ErrorCode.RESPONDER_INELIGIBLE,
                    "所选派发清单中存在无资格负责人（"
                            + String.join("；", failedItems)
                            + "），整批派发已取消，未生成任何正式任务");
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        String previousPhase = incident.getPhase();
        String nextPhase = "ACCEPTED".equals(previousPhase) ? "IN_PROGRESS" : previousPhase;
        int phaseUpdated =
                incidentMapper.transitionPhase(
                        incidentId, incident.getVersion(), nextPhase, now);
        if (phaseUpdated != 1) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "事件并发状态冲突，请刷新后重试");
        }
        long nextIncidentVersion = incident.getVersion() + 1L;

        List<UUID> createdTaskIds = new ArrayList<>(snapshot.selectedItems().size());
        int ordinal = 2;
        for (ReviewedTaskDispatchItemVO item : snapshot.selectedItems()) {
            UUID reqId = UUID.randomUUID();
            IncidentRequirementDO reqDO = new IncidentRequirementDO();
            reqDO.setId(reqId);
            reqDO.setIncidentId(incidentId);
            reqDO.setDescription(item.requirementDescription());
            reqDO.setRequired(item.required());
            reqDO.setCreatedAt(now);
            requirementMapper.insertRequirement(reqDO);

            UUID taskId = UUID.randomUUID();
            IncidentTaskDO taskDO = new IncidentTaskDO();
            taskDO.setId(taskId);
            taskDO.setIncidentId(incidentId);
            taskDO.setRequirementId(reqId);
            taskDO.setTitle(item.title());
            taskDO.setCurrentAssigneeId(item.assigneeId());
            taskDO.setStatus(STATUS_ASSIGNED);
            taskDO.setAcceptanceCriteria(item.acceptanceCriteria());
            taskDO.setDispatchedAt(now);
            taskDO.setDispatchedBy(actor.accountId());
            taskDO.setVersion(1L);
            taskDO.setSourceDraftItemId(conf.draftId() + ":" + item.itemId());
            taskDO.setDispatchConfirmationId(conf.confirmationId());
            taskDO.setUpdatedAt(now);
            taskMapper.insertTask(taskDO);
            createdTaskIds.add(taskId);

            Map<String, Object> taskAudit = new LinkedHashMap<>();
            taskAudit.put("taskId", taskId.toString());
            taskAudit.put("requirementId", reqId.toString());
            taskAudit.put("title", item.title());
            taskAudit.put("required", item.required());
            taskAudit.put("assigneeId", item.assigneeId().toString());
            taskAudit.put("assigneeLogin", item.assigneeLogin());
            taskAudit.put("sourceDraftItemId", taskDO.getSourceDraftItemId());
            auditTrailService.recordFact(
                    "TASK",
                    taskId,
                    1L,
                    ordinal++,
                    "TASK_DISPATCHED",
                    incident.getCampusId(),
                    actor.accountId(),
                    now,
                    null,
                    STATUS_ASSIGNED,
                    incidentId,
                    taskId,
                    conf.confirmationId(),
                    "RESPONDER",
                    writeJson(taskAudit));
        }

        Map<String, Object> batchAudit = new LinkedHashMap<>();
        batchAudit.put("confirmationId", conf.confirmationId().toString());
        batchAudit.put("draftId", conf.draftId().toString());
        batchAudit.put("revisionNo", conf.confirmedRevisionNo());
        batchAudit.put("taskCount", createdTaskIds.size());
        batchAudit.put("taskIds", createdTaskIds.stream().map(UUID::toString).toList());
        auditTrailService.recordFact(
                "INCIDENT",
                incidentId,
                nextIncidentVersion,
                1,
                "INCIDENT_TASKS_DISPATCHED",
                incident.getCampusId(),
                actor.accountId(),
                now,
                previousPhase,
                nextPhase,
                incidentId,
                null,
                conf.confirmationId(),
                "ADMIN",
                writeJson(batchAudit));

        actionDraftService.markDraftExecuted(conf.draftId(), now);

        Map<String, Object> receiptSummary = new LinkedHashMap<>();
        receiptSummary.put("incidentId", incidentId.toString());
        receiptSummary.put("confirmationId", conf.confirmationId().toString());
        receiptSummary.put("incidentPhase", nextPhase);
        receiptSummary.put("incidentVersion", nextIncidentVersion);
        receiptSummary.put("taskCount", createdTaskIds.size());
        receiptSummary.put("taskIds", createdTaskIds.stream().map(UUID::toString).toList());
        CommandReceiptRecord receipt =
                commandReceiptService.recordReceipt(
                        actor.accountId(),
                        OP_DISPATCH_TASKS,
                        idempotencyKey,
                        requestDigest,
                        conf.confirmationId(),
                        incidentId,
                        writeJson(receiptSummary),
                        now);

        List<TaskSummaryVO> dispatchedTasks =
                taskMapper.selectTasksByConfirmationId(conf.confirmationId()).stream()
                        .map(TaskDispatchService::toTaskSummary)
                        .toList();

        return new ExecuteTaskDispatchResponse(
                false,
                receipt.receiptId(),
                conf.confirmationId(),
                incidentId,
                nextPhase,
                nextIncidentVersion,
                formatUtc(now),
                dispatchedTasks);
    }

    private ExecuteTaskDispatchResponse handleConcurrentIntegrityConflict(
            AuthenticatedActor actor,
            UUID incidentId,
            ExecuteTaskDispatchRequest request,
            String idempotencyKey,
            String requestDigest,
            String traceId) {
        Optional<CommandReceiptRecord> byKey =
                commandReceiptService.findByActorOperationAndKey(
                        actor.accountId(), OP_DISPATCH_TASKS, idempotencyKey);
        if (byKey.isPresent()) {
            if (!requestDigest.equals(byKey.get().requestDigest())) {
                throw BizException.conflict(
                        ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的任务派发请求");
            }
            IncidentDO inc = incidentMapper.selectById(incidentId);
            return buildReplayedResponse(inc, byKey.get());
        }
        Optional<CommandReceiptRecord> byConf =
                commandReceiptService.findByConfirmationId(request.confirmationId());
        if (byConf.isPresent()
                && byConf.get().actorId().equals(actor.accountId())
                && requestDigest.equals(byConf.get().requestDigest())) {
            IncidentDO inc = incidentMapper.selectById(incidentId);
            return buildReplayedResponse(inc, byConf.get());
        }
        auditTrailService.recordAttempt(
                traceId,
                actor.accountId(),
                null,
                OP_DISPATCH_TASKS,
                incidentId,
                request.confirmationId(),
                "REJECTED",
                ErrorCode.VERSION_CONFLICT);
        throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "并发任务派发冲突，请刷新事件与任务清单后核对");
    }

    private ExecuteTaskDispatchResponse buildReplayedResponse(
            IncidentDO incident, CommandReceiptRecord receipt) {
        UUID confirmationId = receipt.confirmationId();
        List<TaskSummaryVO> tasks =
                confirmationId == null
                        ? List.of()
                        : taskMapper.selectTasksByConfirmationId(confirmationId).stream()
                                .map(TaskDispatchService::toTaskSummary)
                                .toList();
        String phase = incident == null ? "IN_PROGRESS" : incident.getPhase();
        long version = incident == null || incident.getVersion() == null ? 1L : incident.getVersion();
        return new ExecuteTaskDispatchResponse(
                true,
                receipt.receiptId(),
                confirmationId,
                receipt.resultRef(),
                phase,
                version,
                formatUtc(receipt.executedAt()),
                tasks);
    }

    public TaskListResponse listTasks(
            AuthenticatedActor actor,
            UUID incidentId,
            UUID campusId,
            UUID assigneeId,
            String status,
            int page,
            int size) {
        if (actor == null) {
            throw BizException.unauthenticated("未检测到有效登录会话");
        }
        if (actor.isStudentStaff()) {
            throw BizException.forbidden("师生角色无权查询协同任务列表");
        }
        if (page < 1 || size < 1 || size > 100) {
            throw BizException.validationError("分页参数无效：page >= 1，size 须在 1–100 之间");
        }
        String normalizedStatus = normalizeOptionalStatus(status);
        int offset = (page - 1) * size;

        if (actor.isResponder()) {
            if (assigneeId != null && !assigneeId.equals(actor.accountId())) {
                throw BizException.forbidden("处置人员仅可查询本人名下的协同任务");
            }
            if (campusId != null && !campusId.equals(actor.homeCampusId())) {
                throw BizException.forbidden("处置人员仅可查询本人所属校区的任务");
            }
            List<TaskViewRow> rows =
                    taskMapper.selectTaskPage(
                            null, incidentId, actor.accountId(), normalizedStatus, size, offset);
            long total =
                    taskMapper.countTaskPage(
                            null, incidentId, actor.accountId(), normalizedStatus);
            return new TaskListResponse(
                    page, size, total, rows.stream().map(TaskDispatchService::toTaskSummary).toList());
        }

        // DUTY_ADMIN
        Set<UUID> effectiveCampuses;
        if (campusId != null) {
            if (!actor.hasCampusGrant(campusId)) {
                throw BizException.forbidden("当前管理员未获该校区的管理授权");
            }
            effectiveCampuses = Set.of(campusId);
        } else {
            effectiveCampuses = actor.authorizedCampusIds();
        }
        if (effectiveCampuses.isEmpty()) {
            return new TaskListResponse(page, size, 0L, List.of());
        }
        if (incidentId != null) {
            IncidentDO inc = incidentMapper.selectById(incidentId);
            if (inc == null || !actor.hasCampusGrant(inc.getCampusId())) {
                throw BizException.notFound("事件不存在或不在当前管理校区范围内");
            }
        }
        List<TaskViewRow> rows =
                taskMapper.selectTaskPage(
                        effectiveCampuses, incidentId, assigneeId, normalizedStatus, size, offset);
        long total =
                taskMapper.countTaskPage(
                        effectiveCampuses, incidentId, assigneeId, normalizedStatus);
        return new TaskListResponse(
                page, size, total, rows.stream().map(TaskDispatchService::toTaskSummary).toList());
    }

    public TaskDetailResponse getTaskDetail(AuthenticatedActor actor, UUID taskId) {
        if (actor == null) {
            throw BizException.unauthenticated("未检测到有效登录会话");
        }
        if (actor.isStudentStaff()) {
            throw BizException.forbidden("师生角色无权查看协同任务详情");
        }
        TaskViewRow row = taskMapper.selectTaskViewById(taskId);
        if (row == null) {
            throw BizException.notFound("协同任务不存在");
        }
        if (actor.isResponder()) {
            if (!actor.accountId().equals(row.getCurrentAssigneeId())) {
                throw BizException.notFound("协同任务不存在或不属于当前处置人员");
            }
        } else if (!actor.hasCampusGrant(row.getCampusId())) {
            throw BizException.notFound("协同任务不存在或不在当前管理校区范围内");
        }

        List<ReportAttachmentVO> attachments =
                attachmentMapper.selectByIncidentId(row.getIncidentId()).stream()
                        .map(
                                a ->
                                        new ReportAttachmentVO(
                                                a.getFileId(),
                                                a.getOriginalFilename(),
                                                a.getMediaType(),
                                                a.getSize() == null ? 0L : a.getSize(),
                                                formatUtc(a.getCreatedAt())))
                        .toList();

        List<DraftCitationVO> recordedCitations =
                actionDraftService.listCitationsForConfirmation(row.getDispatchConfirmationId());
        List<TaskBasisCitationVO> basisCitations =
                recordedCitations.stream()
                        .map(
                                c ->
                                        new TaskBasisCitationVO(
                                                c.clauseVersionId(),
                                                c.clauseId(),
                                                c.recordedMaterialRevision(),
                                                c.isCritical(),
                                                c.supportedStatement(),
                                                c.locator(),
                                                c.edition(),
                                                c.sourceTitle()))
                        .toList();

        TaskIncidentSummaryVO incidentSummary =
                new TaskIncidentSummaryVO(
                        row.getIncidentId(),
                        row.getCampusId(),
                        row.getCampusCode(),
                        row.getCampusName(),
                        row.getIncidentLocationSummary(),
                        row.getIncidentPhase(),
                        row.getIncidentRisk(),
                        row.getPrimaryWarningTitle(),
                        row.getIncidentAcceptedAt() == null
                                ? null
                                : formatUtc(row.getIncidentAcceptedAt()));

        return new TaskDetailResponse(
                row.getTaskId(),
                row.getIncidentId(),
                row.getRequirementId(),
                row.getCampusId(),
                row.getCampusCode(),
                row.getCampusName(),
                row.getTitle(),
                row.getRequirementDescription(),
                Boolean.TRUE.equals(row.getRequired()),
                row.getCurrentAssigneeId(),
                row.getCurrentAssigneeLogin(),
                row.getCurrentAssigneeName(),
                row.getStatus(),
                row.getAcceptanceCriteria(),
                row.getSourceDraftItemId(),
                row.getDispatchConfirmationId(),
                row.getDispatchedBy(),
                row.getDispatchedByName(),
                formatUtc(row.getDispatchedAt()),
                row.getVersion() == null ? 1L : row.getVersion(),
                incidentSummary,
                attachments,
                basisCitations);
    }

    private static TaskSummaryVO toTaskSummary(TaskViewRow row) {
        return new TaskSummaryVO(
                row.getTaskId(),
                row.getIncidentId(),
                row.getRequirementId(),
                row.getCampusId(),
                row.getCampusCode(),
                row.getCampusName(),
                row.getIncidentLocationSummary(),
                row.getIncidentPhase(),
                row.getIncidentRisk(),
                row.getTitle(),
                row.getRequirementDescription(),
                Boolean.TRUE.equals(row.getRequired()),
                row.getCurrentAssigneeId(),
                row.getCurrentAssigneeLogin(),
                row.getCurrentAssigneeName(),
                row.getStatus(),
                row.getAcceptanceCriteria(),
                row.getSourceDraftItemId(),
                row.getDispatchConfirmationId(),
                formatUtc(row.getDispatchedAt()),
                row.getVersion() == null ? 1L : row.getVersion());
    }

    private static String normalizeOptionalStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if (!VALID_TASK_STATUSES.contains(normalized)) {
            throw BizException.validationError("无效的任务状态 status: " + raw);
        }
        return normalized;
    }

    private static String requireIdempotencyKey(String raw) {
        if (raw == null || raw.isBlank()) {
            throw BizException.validationError("任务派发必须提供请求头 Idempotency-Key");
        }
        String trimmed = raw.trim();
        if (trimmed.length() > 128) {
            throw BizException.validationError("Idempotency-Key 长度不能超过 128 字符");
        }
        return trimmed;
    }

    private static String computeDispatchDigest(
            UUID incidentId, UUID confirmationId, Long expectedIncidentVersion) {
        return TokenDigester.sha256Hex(
                "DISPATCH_TASKS:v1|" + incidentId + "|" + confirmationId + "|" + expectedIncidentVersion);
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
