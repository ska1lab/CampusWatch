package com.campuswatch.module.incident.service;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.common.security.TokenDigester;
import com.campuswatch.module.confirmation.controller.vo.ReviewedTaskCancellationSnapshotVO;
import com.campuswatch.module.confirmation.service.ActionDraftService;
import com.campuswatch.module.confirmation.service.TaskCancellationConfirmationExecutionContext;
import com.campuswatch.module.file.service.FileAssetService;
import com.campuswatch.module.file.service.FileAssetSnapshot;
import com.campuswatch.module.file.service.FilePurpose;
import com.campuswatch.module.identity.service.IdentityAuthorizationService;
import com.campuswatch.module.incident.controller.vo.ExecuteTaskCancellationRequest;
import com.campuswatch.module.incident.controller.vo.ExecuteTaskCancellationResponse;
import com.campuswatch.module.incident.controller.vo.IncidentRequirementVO;
import com.campuswatch.module.incident.controller.vo.ReportAttachmentVO;
import com.campuswatch.module.incident.controller.vo.ReviewTaskRequest;
import com.campuswatch.module.incident.controller.vo.ReviewTaskResponse;
import com.campuswatch.module.incident.controller.vo.SubmitTaskFeedbackRequest;
import com.campuswatch.module.incident.controller.vo.SubmitTaskFeedbackResponse;
import com.campuswatch.module.incident.controller.vo.TaskDetailResponse;
import com.campuswatch.module.incident.controller.vo.TaskFeedbackVO;
import com.campuswatch.module.incident.controller.vo.TaskReviewVO;
import com.campuswatch.module.incident.dal.IncidentMapper;
import com.campuswatch.module.incident.dal.IncidentRequirementMapper;
import com.campuswatch.module.incident.dal.IncidentTaskMapper;
import com.campuswatch.module.incident.dal.TaskFeedbackMapper;
import com.campuswatch.module.incident.dal.TaskReviewMapper;
import com.campuswatch.module.incident.dal.dataobject.FeedbackAttachmentRow;
import com.campuswatch.module.incident.dal.dataobject.IncidentDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentRequirementDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentRequirementRow;
import com.campuswatch.module.incident.dal.dataobject.IncidentTaskDO;
import com.campuswatch.module.incident.dal.dataobject.TaskFeedbackDO;
import com.campuswatch.module.incident.dal.dataobject.TaskFeedbackRow;
import com.campuswatch.module.incident.dal.dataobject.TaskReviewDO;
import com.campuswatch.module.incident.dal.dataobject.TaskReviewRow;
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
import java.util.LinkedHashSet;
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
 * Deterministic application service for task progress/result feedback, admin review
 * (accept/reject), and human-confirmed cancellation (CANCEL_TASK / CANCEL_AND_WAIVE). Always locks
 * incident before confirmation, task, and requirement to enforce a deadlock-free global lock order.
 */
@Service
public class TaskLifecycleService {

    public static final String OP_SUBMIT_FEEDBACK = "SUBMIT_TASK_FEEDBACK";
    public static final String OP_REVIEW_TASK = "REVIEW_TASK";
    public static final String OP_CANCEL_TASK = "CANCEL_TASK";
    public static final String OP_CANCEL_AND_WAIVE = "CANCEL_AND_WAIVE";

    public static final String KIND_PROGRESS = "PROGRESS";
    public static final String KIND_FINAL_RESULT = "FINAL_RESULT";
    public static final String RESULT_ACCEPT = "ACCEPT";
    public static final String RESULT_REJECT = "REJECT";

    private static final Set<String> VALID_FEEDBACK_KINDS = Set.of(KIND_PROGRESS, KIND_FINAL_RESULT);
    private static final Set<String> VALID_REVIEW_RESULTS = Set.of(RESULT_ACCEPT, RESULT_REJECT);
    private static final Set<String> MUTABLE_TASK_STATUSES =
            Set.of("ASSIGNED", "IN_PROGRESS", "SUBMITTED");

    private final IncidentMapper incidentMapper;
    private final IncidentRequirementMapper requirementMapper;
    private final IncidentTaskMapper taskMapper;
    private final TaskFeedbackMapper feedbackMapper;
    private final TaskReviewMapper reviewMapper;
    private final TaskDispatchService taskDispatchService;
    private final ActionDraftService actionDraftService;
    private final FileAssetService fileAssetService;
    private final IdentityAuthorizationService authorizationService;
    private final CommandReceiptService commandReceiptService;
    private final AuditTrailService auditTrailService;
    private final TransactionOperations transactionOperations;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public TaskLifecycleService(
            IncidentMapper incidentMapper,
            IncidentRequirementMapper requirementMapper,
            IncidentTaskMapper taskMapper,
            TaskFeedbackMapper feedbackMapper,
            TaskReviewMapper reviewMapper,
            TaskDispatchService taskDispatchService,
            ActionDraftService actionDraftService,
            FileAssetService fileAssetService,
            IdentityAuthorizationService authorizationService,
            CommandReceiptService commandReceiptService,
            AuditTrailService auditTrailService,
            TransactionOperations transactionOperations,
            ObjectMapper objectMapper,
            Clock clock) {
        this.incidentMapper = incidentMapper;
        this.requirementMapper = requirementMapper;
        this.taskMapper = taskMapper;
        this.feedbackMapper = feedbackMapper;
        this.reviewMapper = reviewMapper;
        this.taskDispatchService = taskDispatchService;
        this.actionDraftService = actionDraftService;
        this.fileAssetService = fileAssetService;
        this.authorizationService = authorizationService;
        this.commandReceiptService = commandReceiptService;
        this.auditTrailService = auditTrailService;
        this.transactionOperations = transactionOperations;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public SubmitTaskFeedbackResponse submitFeedback(
            AuthenticatedActor actor,
            UUID taskId,
            SubmitTaskFeedbackRequest request,
            String idempotencyKey,
            String traceId) {
        authorizationService.requireRole(actor, ActorRole.RESPONDER);

        String kind = normalizeFeedbackKind(request.kind());
        String content = request.content() == null ? "" : request.content().trim();
        if (content.isEmpty() || content.length() > 4000) {
            throw BizException.validationError("反馈内容 content 长度必须为 1–4000 字符");
        }
        List<UUID> attachmentIds = normalizeAndValidateFeedbackAttachments(actor, request.attachmentIds());
        String normalizedKey = normalizeOptionalKey(idempotencyKey);
        String requestDigest =
                computeFeedbackDigest(
                        taskId, kind, content, request.expectedTaskVersion(), attachmentIds);

        try {
            return transactionOperations.execute(
                    status ->
                            submitFeedbackInTransaction(
                                    actor,
                                    taskId,
                                    kind,
                                    content,
                                    request.expectedTaskVersion(),
                                    attachmentIds,
                                    normalizedKey,
                                    requestDigest,
                                    traceId));
        } catch (DataIntegrityViolationException ex) {
            if (normalizedKey != null) {
                Optional<CommandReceiptRecord> byKey =
                        commandReceiptService.findByActorOperationAndKey(
                                actor.accountId(), OP_SUBMIT_FEEDBACK, normalizedKey);
                if (byKey.isPresent()) {
                    if (!requestDigest.equals(byKey.get().requestDigest())) {
                        throw BizException.conflict(
                                ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的反馈提交");
                    }
                    return buildReplayedFeedbackResponse(actor, taskId, byKey.get());
                }
            }
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "任务并发更新冲突，请刷新任务详情后重试");
        }
    }

    private SubmitTaskFeedbackResponse submitFeedbackInTransaction(
            AuthenticatedActor actor,
            UUID taskId,
            String kind,
            String content,
            Long expectedTaskVersion,
            List<UUID> attachmentIds,
            String normalizedKey,
            String requestDigest,
            String traceId) {
        IncidentTaskDO initial = taskMapper.selectById(taskId);
        if (initial == null) {
            throw BizException.notFound("协同任务不存在或不属于当前处置人员");
        }

        // Global lock order: incident -> incident_task
        IncidentDO incident = incidentMapper.selectByIdForUpdate(initial.getIncidentId());
        IncidentTaskDO task = taskMapper.selectByIdForUpdate(taskId);
        if (incident == null || task == null || !actor.accountId().equals(task.getCurrentAssigneeId())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident == null ? null : incident.getCampusId(),
                    OP_SUBMIT_FEEDBACK,
                    taskId,
                    null,
                    "REJECTED",
                    ErrorCode.NOT_FOUND);
            throw BizException.notFound("协同任务不存在或不属于当前处置人员");
        }

        if (normalizedKey != null) {
            Optional<CommandReceiptRecord> existing =
                    commandReceiptService.findByActorOperationAndKey(
                            actor.accountId(), OP_SUBMIT_FEEDBACK, normalizedKey);
            if (existing.isPresent()) {
                CommandReceiptRecord receipt = existing.get();
                if (!requestDigest.equals(receipt.requestDigest())) {
                    auditTrailService.recordAttempt(
                            traceId,
                            actor.accountId(),
                            incident.getCampusId(),
                            OP_SUBMIT_FEEDBACK,
                            taskId,
                            null,
                            "REJECTED",
                            ErrorCode.IDEMPOTENCY_CONFLICT);
                    throw BizException.conflict(
                            ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的反馈提交");
                }
                return buildReplayedFeedbackResponse(actor, taskId, receipt);
            }
        }

        if ("CLOSED".equals(incident.getPhase())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_SUBMIT_FEEDBACK,
                    taskId,
                    null,
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "事件已结案，不可再提交任务反馈");
        }

        String currentStatus = task.getStatus();
        if (!"ASSIGNED".equals(currentStatus) && !"IN_PROGRESS".equals(currentStatus)) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_SUBMIT_FEEDBACK,
                    taskId,
                    null,
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(
                    ErrorCode.VERSION_CONFLICT,
                    "当前任务状态为 " + currentStatus + "，仅已派发或执行中的任务可提交反馈");
        }

        if (!expectedTaskVersion.equals(task.getVersion())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_SUBMIT_FEEDBACK,
                    taskId,
                    null,
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(
                    ErrorCode.VERSION_CONFLICT,
                    "任务版本冲突（当前版本 " + task.getVersion() + "），请刷新任务详情后重试");
        }

        String nextStatus = KIND_FINAL_RESULT.equals(kind) ? "SUBMITTED" : "IN_PROGRESS";
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        long nextVersion = task.getVersion() + 1L;
        long assignmentVersion =
                task.getAssignmentVersion() == null ? 1L : task.getAssignmentVersion();

        int updated = taskMapper.transitionStatus(taskId, task.getVersion(), nextStatus, now);
        if (updated != 1) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "任务并发更新冲突，请刷新后重试");
        }

        UUID feedbackId = UUID.randomUUID();
        TaskFeedbackDO feedbackDO = new TaskFeedbackDO();
        feedbackDO.setId(feedbackId);
        feedbackDO.setTaskId(taskId);
        feedbackDO.setAuthorId(actor.accountId());
        feedbackDO.setKind(kind);
        feedbackDO.setSubmittedAt(now);
        feedbackDO.setContent(content);
        feedbackDO.setAssignmentVersion(assignmentVersion);
        feedbackDO.setTaskVersion(nextVersion);
        feedbackMapper.insertFeedback(feedbackDO);

        for (UUID assetId : attachmentIds) {
            feedbackMapper.insertAttachmentIgnoreDuplicate(feedbackId, assetId, now);
        }

        Map<String, Object> auditDetails = new LinkedHashMap<>();
        auditDetails.put("taskId", taskId.toString());
        auditDetails.put("feedbackId", feedbackId.toString());
        auditDetails.put("kind", kind);
        auditDetails.put("assignmentVersion", assignmentVersion);
        auditDetails.put("attachmentCount", attachmentIds.size());
        auditDetails.put("contentSummary", truncate(content, 200));
        auditTrailService.recordFact(
                "TASK",
                taskId,
                nextVersion,
                1,
                KIND_FINAL_RESULT.equals(kind)
                        ? "TASK_RESULT_SUBMITTED"
                        : "TASK_PROGRESS_REPORTED",
                incident.getCampusId(),
                actor.accountId(),
                now,
                currentStatus,
                nextStatus,
                incident.getId(),
                taskId,
                null,
                "RESPONDER",
                writeJson(auditDetails));

        if (normalizedKey != null) {
            commandReceiptService.recordReceipt(
                    actor.accountId(),
                    OP_SUBMIT_FEEDBACK,
                    normalizedKey,
                    requestDigest,
                    null,
                    feedbackId,
                    writeJson(Map.of("taskId", taskId.toString(), "feedbackId", feedbackId.toString())),
                    now);
        }

        TaskFeedbackVO feedbackVo = loadFeedbackVo(feedbackId);
        TaskDetailResponse detail = taskDispatchService.getTaskDetail(actor, taskId);
        return new SubmitTaskFeedbackResponse(false, feedbackVo, detail);
    }

    public ReviewTaskResponse reviewTask(
            AuthenticatedActor actor,
            UUID taskId,
            ReviewTaskRequest request,
            String idempotencyKey,
            String traceId) {
        authorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);

        String result = normalizeReviewResult(request.result());
        String reason = trimToNull(request.reason());
        if (RESULT_REJECT.equals(result) && (reason == null || reason.length() > 1000)) {
            throw BizException.validationError("退回补充（REJECT）必须填写 1–1000 字符的退回原因 reason");
        }
        if (reason != null && reason.length() > 1000) {
            throw BizException.validationError("验收意见 reason 长度不能超过 1000 字符");
        }
        String normalizedKey = normalizeOptionalKey(idempotencyKey);
        String requestDigest =
                computeReviewDigest(
                        taskId,
                        request.feedbackId(),
                        result,
                        reason,
                        request.expectedTaskVersion());

        try {
            return transactionOperations.execute(
                    status ->
                            reviewTaskInTransaction(
                                    actor,
                                    taskId,
                                    request.feedbackId(),
                                    result,
                                    reason,
                                    request.expectedTaskVersion(),
                                    normalizedKey,
                                    requestDigest,
                                    traceId));
        } catch (DataIntegrityViolationException ex) {
            if (normalizedKey != null) {
                Optional<CommandReceiptRecord> byKey =
                        commandReceiptService.findByActorOperationAndKey(
                                actor.accountId(), OP_REVIEW_TASK, normalizedKey);
                if (byKey.isPresent()) {
                    if (!requestDigest.equals(byKey.get().requestDigest())) {
                        throw BizException.conflict(
                                ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的验收决定");
                    }
                    return buildReplayedReviewResponse(actor, taskId, byKey.get());
                }
            }
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "并发验收冲突，该反馈已被评审或任务状态已改变");
        }
    }

    private ReviewTaskResponse reviewTaskInTransaction(
            AuthenticatedActor actor,
            UUID taskId,
            UUID feedbackId,
            String result,
            String reason,
            Long expectedTaskVersion,
            String normalizedKey,
            String requestDigest,
            String traceId) {
        IncidentTaskDO initial = taskMapper.selectById(taskId);
        if (initial == null) {
            throw BizException.notFound("协同任务不存在或不在当前管理校区范围内");
        }

        // Global lock order: incident -> incident_task
        IncidentDO incident = incidentMapper.selectByIdForUpdate(initial.getIncidentId());
        if (incident == null || !actor.hasCampusGrant(incident.getCampusId())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident == null ? null : incident.getCampusId(),
                    OP_REVIEW_TASK,
                    taskId,
                    null,
                    "REJECTED",
                    ErrorCode.NOT_FOUND);
            throw BizException.notFound("协同任务不存在或不在当前管理校区范围内");
        }

        IncidentTaskDO task = taskMapper.selectByIdForUpdate(taskId);
        if (task == null) {
            throw BizException.notFound("协同任务不存在");
        }

        if (normalizedKey != null) {
            Optional<CommandReceiptRecord> existing =
                    commandReceiptService.findByActorOperationAndKey(
                            actor.accountId(), OP_REVIEW_TASK, normalizedKey);
            if (existing.isPresent()) {
                CommandReceiptRecord receipt = existing.get();
                if (!requestDigest.equals(receipt.requestDigest())) {
                    auditTrailService.recordAttempt(
                            traceId,
                            actor.accountId(),
                            incident.getCampusId(),
                            OP_REVIEW_TASK,
                            taskId,
                            null,
                            "REJECTED",
                            ErrorCode.IDEMPOTENCY_CONFLICT);
                    throw BizException.conflict(
                            ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的验收决定");
                }
                return buildReplayedReviewResponse(actor, taskId, receipt);
            }
        }

        if ("CLOSED".equals(incident.getPhase())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_REVIEW_TASK,
                    taskId,
                    null,
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "事件已结案，不可再评审任务");
        }

        if (!"SUBMITTED".equals(task.getStatus())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_REVIEW_TASK,
                    taskId,
                    null,
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(
                    ErrorCode.VERSION_CONFLICT,
                    "仅待验收（SUBMITTED）状态的任务可执行验收或退回，当前状态为 " + task.getStatus());
        }

        if (!expectedTaskVersion.equals(task.getVersion())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_REVIEW_TASK,
                    taskId,
                    null,
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(
                    ErrorCode.VERSION_CONFLICT,
                    "任务版本冲突（当前版本 " + task.getVersion() + "），请刷新后重试");
        }

        long assignmentVersion =
                task.getAssignmentVersion() == null ? 1L : task.getAssignmentVersion();
        TaskFeedbackDO latestFinal =
                feedbackMapper.selectLatestFinalResultForAssignment(taskId, assignmentVersion);
        if (latestFinal == null || !latestFinal.getId().equals(feedbackId)) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_REVIEW_TASK,
                    taskId,
                    null,
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(
                    ErrorCode.VERSION_CONFLICT, "只能对当前负责轮次最新提交的最终结果（FINAL_RESULT）执行验收");
        }
        if (reviewMapper.selectRowByFeedbackId(feedbackId) != null) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_REVIEW_TASK,
                    taskId,
                    null,
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "该次结果反馈已有验收决定，不可重复验收");
        }

        String nextStatus = RESULT_ACCEPT.equals(result) ? "ACCEPTED" : "IN_PROGRESS";
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        long nextTaskVersion = task.getVersion() + 1L;

        int updated = taskMapper.transitionStatus(taskId, task.getVersion(), nextStatus, now);
        if (updated != 1) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "任务并发评审冲突，请刷新后重试");
        }

        UUID reviewId = UUID.randomUUID();
        TaskReviewDO reviewDO = new TaskReviewDO();
        reviewDO.setId(reviewId);
        reviewDO.setTaskId(taskId);
        reviewDO.setFeedbackId(feedbackId);
        reviewDO.setAdminId(actor.accountId());
        reviewDO.setResult(result);
        reviewDO.setReason(reason);
        reviewDO.setReviewedAt(now);
        reviewMapper.insertReview(reviewDO);

        Map<String, Object> auditDetails = new LinkedHashMap<>();
        auditDetails.put("taskId", taskId.toString());
        auditDetails.put("feedbackId", feedbackId.toString());
        auditDetails.put("reviewId", reviewId.toString());
        auditDetails.put("result", result);
        if (reason != null) {
            auditDetails.put("reason", reason);
        }
        auditTrailService.recordFact(
                "TASK",
                taskId,
                nextTaskVersion,
                1,
                RESULT_ACCEPT.equals(result) ? "TASK_ACCEPTED" : "TASK_RETURNED",
                incident.getCampusId(),
                actor.accountId(),
                now,
                "SUBMITTED",
                nextStatus,
                incident.getId(),
                taskId,
                null,
                "RESPONDER",
                writeJson(auditDetails));

        if (normalizedKey != null) {
            commandReceiptService.recordReceipt(
                    actor.accountId(),
                    OP_REVIEW_TASK,
                    normalizedKey,
                    requestDigest,
                    null,
                    reviewId,
                    writeJson(Map.of("taskId", taskId.toString(), "reviewId", reviewId.toString())),
                    now);
        }

        TaskReviewRow reviewRow = reviewMapper.selectRowById(reviewId);
        TaskDetailResponse detail = taskDispatchService.getTaskDetail(actor, taskId);
        return new ReviewTaskResponse(false, toReviewVo(reviewRow), detail);
    }

    public ExecuteTaskCancellationResponse cancelTask(
            AuthenticatedActor actor,
            UUID taskId,
            ExecuteTaskCancellationRequest request,
            String idempotencyKey,
            String traceId) {
        authorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        String normalizedKey = requireIdempotencyKey(idempotencyKey, "任务撤销必须提供请求头 Idempotency-Key");

        String mode = normalizeCancelMode(request.mode());
        String waiverReason = trimToNull(request.waiverReason());
        if (ActionDraftService.ACTION_CANCEL_AND_WAIVE.equals(mode)) {
            if (waiverReason == null || waiverReason.length() > 1000) {
                throw BizException.validationError(
                        "必办事项撤销并豁免（CANCEL_AND_WAIVE）必须填写 1–1000 字符的非空豁免理由 waiverReason");
            }
        }
        String operation =
                ActionDraftService.ACTION_CANCEL_AND_WAIVE.equals(mode)
                        ? OP_CANCEL_AND_WAIVE
                        : OP_CANCEL_TASK;
        String requestDigest =
                computeCancellationDigest(
                        taskId,
                        mode,
                        request.confirmationId(),
                        request.expectedIncidentVersion(),
                        request.expectedTaskVersion(),
                        waiverReason);

        try {
            return transactionOperations.execute(
                    status ->
                            cancelTaskInTransaction(
                                    actor,
                                    taskId,
                                    mode,
                                    operation,
                                    request,
                                    waiverReason,
                                    normalizedKey,
                                    requestDigest,
                                    traceId));
        } catch (DataIntegrityViolationException ex) {
            return handleConcurrentCancellationConflict(
                    actor, taskId, mode, operation, request, normalizedKey, requestDigest, traceId);
        }
    }

    private ExecuteTaskCancellationResponse cancelTaskInTransaction(
            AuthenticatedActor actor,
            UUID taskId,
            String mode,
            String operation,
            ExecuteTaskCancellationRequest request,
            String waiverReason,
            String idempotencyKey,
            String requestDigest,
            String traceId) {
        IncidentTaskDO initial = taskMapper.selectById(taskId);
        if (initial == null) {
            throw BizException.notFound("协同任务不存在或不在当前管理校区范围内");
        }

        // Strict global lock order: incident -> action_confirmation -> incident_task -> incident_requirement
        IncidentDO incident = incidentMapper.selectByIdForUpdate(initial.getIncidentId());
        if (incident == null || !actor.hasCampusGrant(incident.getCampusId())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident == null ? null : incident.getCampusId(),
                    operation,
                    taskId,
                    request.confirmationId(),
                    "REJECTED",
                    ErrorCode.NOT_FOUND);
            throw BizException.notFound("协同任务不存在或不在当前管理校区范围内");
        }

        Optional<CommandReceiptRecord> existingByKey =
                commandReceiptService.findByActorOperationAndKey(
                        actor.accountId(), operation, idempotencyKey);
        if (existingByKey.isPresent()) {
            CommandReceiptRecord receipt = existingByKey.get();
            if (!requestDigest.equals(receipt.requestDigest())) {
                auditTrailService.recordAttempt(
                        traceId,
                        actor.accountId(),
                        incident.getCampusId(),
                        operation,
                        taskId,
                        request.confirmationId(),
                        "REJECTED",
                        ErrorCode.IDEMPOTENCY_CONFLICT);
                throw BizException.conflict(
                        ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的任务撤销请求");
            }
            return buildReplayedCancellationResponse(actor, incident, taskId, mode, receipt);
        }

        Optional<TaskCancellationConfirmationExecutionContext> confOpt =
                actionDraftService.lockTaskCancellationConfirmationForExecution(
                        request.confirmationId());
        if (confOpt.isEmpty()) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    operation,
                    taskId,
                    request.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(ErrorCode.STALE_CONFIRMATION, "确认凭据不存在或类型不匹配");
        }

        TaskCancellationConfirmationExecutionContext conf = confOpt.get();
        Optional<CommandReceiptRecord> existingByConf =
                commandReceiptService.findByConfirmationId(conf.confirmationId());
        if (existingByConf.isPresent()) {
            CommandReceiptRecord receipt = existingByConf.get();
            if (receipt.actorId().equals(actor.accountId())
                    && requestDigest.equals(receipt.requestDigest())) {
                return buildReplayedCancellationResponse(actor, incident, taskId, mode, receipt);
            }
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    operation,
                    taskId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(ErrorCode.STALE_CONFIRMATION, "该确认凭据已被其他任务撤销执行消耗");
        }

        if (!conf.actorId().equals(actor.accountId())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    operation,
                    taskId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.FORBIDDEN);
            throw BizException.forbidden("不能使用其他管理员的确认凭据撤销任务");
        }

        // Reject spoofing (e.g., using CANCEL_TASK confirmation for CANCEL_AND_WAIVE)
        if (!mode.equals(conf.actionType())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    operation,
                    taskId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(
                    ErrorCode.STALE_CONFIRMATION,
                    "确认凭据动作类型不匹配（请求 "
                            + mode
                            + "，但凭据为 "
                            + conf.actionType()
                            + "），任务与必办事项保持不变");
        }

        IncidentTaskDO task = taskMapper.selectByIdForUpdate(taskId);
        IncidentRequirementDO req = requirementMapper.selectByIdForUpdate(task.getRequirementId());
        ReviewedTaskCancellationSnapshotVO snap = conf.snapshot();

        if (!conf.targetTaskId().equals(taskId)
                || !snap.incidentId().equals(incident.getId())
                || !snap.requirementId().equals(req.getId())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    operation,
                    taskId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(ErrorCode.STALE_CONFIRMATION, "确认凭据与目标任务、事件或事项不匹配");
        }

        if (conf.confirmedRevisionNo() != conf.currentDraftRevisionNo()
                || ActionDraftService.STATUS_DISMISSED.equals(conf.draftStatus())
                || actionDraftService.hasInvalidCriticalCitations(
                        conf.draftId(), conf.confirmedRevisionNo())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    operation,
                    taskId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(ErrorCode.STALE_CONFIRMATION, "撤销草案已修订、驳回或关键依据已失效，请重新确认");
        }

        if ("CLOSED".equals(incident.getPhase())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    operation,
                    taskId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "事件已结案，不可再撤销任务");
        }

        if (!MUTABLE_TASK_STATUSES.contains(task.getStatus())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    operation,
                    taskId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(
                    ErrorCode.VERSION_CONFLICT,
                    "任务已进入终态（" + task.getStatus() + "），不可撤销");
        }

        if (!request.expectedTaskVersion().equals(task.getVersion())
                || conf.expectedTaskVersion() != task.getVersion()
                || !request.expectedIncidentVersion().equals(incident.getVersion())
                || snap.incidentVersion() != incident.getVersion()) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    operation,
                    taskId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(
                    ErrorCode.STALE_CONFIRMATION,
                    "确认后事件或任务版本已变更（事件版本 "
                            + incident.getVersion()
                            + "，任务版本 "
                            + task.getVersion()
                            + "），请刷新后重新确认");
        }

        if (ActionDraftService.ACTION_CANCEL_TASK.equals(mode)
                && Boolean.TRUE.equals(req.getRequired())
                && req.getWaivedAt() == null) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    operation,
                    taskId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(
                    ErrorCode.VERSION_CONFLICT,
                    "普通撤销（CANCEL_TASK）不能解除未豁免必办事项，请改用 CANCEL_AND_WAIVE 或派发接替任务 REPLACE");
        }

        if (ActionDraftService.ACTION_CANCEL_AND_WAIVE.equals(mode)) {
            if (!Boolean.TRUE.equals(req.getRequired()) || req.getWaivedAt() != null) {
                auditTrailService.recordAttempt(
                        traceId,
                        actor.accountId(),
                        incident.getCampusId(),
                        operation,
                        taskId,
                        conf.confirmationId(),
                        "REJECTED",
                        ErrorCode.VERSION_CONFLICT);
                throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "目标事项非未豁免必办事项，不可执行撤销并豁免");
            }
            if (!waiverReason.equals(snap.waiverReason())) {
                auditTrailService.recordAttempt(
                        traceId,
                        actor.accountId(),
                        incident.getCampusId(),
                        operation,
                        taskId,
                        conf.confirmationId(),
                        "REJECTED",
                        ErrorCode.STALE_CONFIRMATION);
                throw BizException.conflict(ErrorCode.STALE_CONFIRMATION, "提交的豁免理由与已确认快照不一致");
            }
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        String previousTaskStatus = task.getStatus();
        long nextTaskVersion = task.getVersion() + 1L;
        long nextIncidentVersion = incident.getVersion() + 1L;

        int taskUpdated =
                taskMapper.cancelTask(taskId, task.getVersion(), conf.confirmationId(), now);
        if (taskUpdated != 1) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "任务并发状态冲突，撤销失败");
        }

        if (ActionDraftService.ACTION_CANCEL_AND_WAIVE.equals(mode)) {
            int waived =
                    requirementMapper.markWaived(
                            req.getId(), now, waiverReason, actor.accountId(), conf.confirmationId());
            if (waived != 1) {
                throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "必办事项状态冲突，豁免失败");
            }
        }

        int incBumped = incidentMapper.bumpVersion(incident.getId(), incident.getVersion(), now);
        if (incBumped != 1) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "事件并发版本冲突，请刷新后重试");
        }

        Map<String, Object> cancelFact = new LinkedHashMap<>();
        cancelFact.put("taskId", taskId.toString());
        cancelFact.put("requirementId", req.getId().toString());
        cancelFact.put("mode", mode);
        cancelFact.put("reason", snap.reason());
        if (waiverReason != null) {
            cancelFact.put("waiverReason", waiverReason);
        }
        auditTrailService.recordFact(
                "TASK",
                taskId,
                nextTaskVersion,
                1,
                "TASK_CANCELLED",
                incident.getCampusId(),
                actor.accountId(),
                now,
                previousTaskStatus,
                "CANCELLED",
                incident.getId(),
                taskId,
                conf.confirmationId(),
                "RESPONDER",
                writeJson(cancelFact));

        if (ActionDraftService.ACTION_CANCEL_AND_WAIVE.equals(mode)) {
            Map<String, Object> waiveFact = new LinkedHashMap<>();
            waiveFact.put("requirementId", req.getId().toString());
            waiveFact.put("taskId", taskId.toString());
            waiveFact.put("description", req.getDescription());
            waiveFact.put("waiverReason", waiverReason);
            auditTrailService.recordFact(
                    "REQUIREMENT",
                    req.getId(),
                    1L,
                    1,
                    "REQUIREMENT_WAIVED",
                    incident.getCampusId(),
                    actor.accountId(),
                    now,
                    "ACTIVE",
                    "WAIVED",
                    incident.getId(),
                    taskId,
                    conf.confirmationId(),
                    "ADMIN",
                    writeJson(waiveFact));
        }

        actionDraftService.markDraftExecuted(conf.draftId(), now);

        Map<String, Object> receiptSummary = new LinkedHashMap<>();
        receiptSummary.put("taskId", taskId.toString());
        receiptSummary.put("incidentId", incident.getId().toString());
        receiptSummary.put("requirementId", req.getId().toString());
        receiptSummary.put("mode", mode);
        receiptSummary.put("incidentVersion", nextIncidentVersion);
        CommandReceiptRecord receipt =
                commandReceiptService.recordReceipt(
                        actor.accountId(),
                        operation,
                        idempotencyKey,
                        requestDigest,
                        conf.confirmationId(),
                        taskId,
                        writeJson(receiptSummary),
                        now);

        TaskDetailResponse taskDetail = taskDispatchService.getTaskDetail(actor, taskId);
        IncidentRequirementVO reqVo = toRequirementVo(requirementMapper.selectRowById(req.getId()), List.of());
        return new ExecuteTaskCancellationResponse(
                false,
                receipt.receiptId(),
                conf.confirmationId(),
                mode,
                nextIncidentVersion,
                formatUtc(now),
                taskDetail,
                reqVo);
    }

    private ExecuteTaskCancellationResponse handleConcurrentCancellationConflict(
            AuthenticatedActor actor,
            UUID taskId,
            String mode,
            String operation,
            ExecuteTaskCancellationRequest request,
            String idempotencyKey,
            String requestDigest,
            String traceId) {
        Optional<CommandReceiptRecord> byKey =
                commandReceiptService.findByActorOperationAndKey(
                        actor.accountId(), operation, idempotencyKey);
        if (byKey.isPresent()) {
            if (!requestDigest.equals(byKey.get().requestDigest())) {
                throw BizException.conflict(
                        ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的任务撤销请求");
            }
            IncidentTaskDO t = taskMapper.selectById(taskId);
            IncidentDO inc = t == null ? null : incidentMapper.selectById(t.getIncidentId());
            return buildReplayedCancellationResponse(actor, inc, taskId, mode, byKey.get());
        }
        Optional<CommandReceiptRecord> byConf =
                commandReceiptService.findByConfirmationId(request.confirmationId());
        if (byConf.isPresent()
                && byConf.get().actorId().equals(actor.accountId())
                && requestDigest.equals(byConf.get().requestDigest())) {
            IncidentTaskDO t = taskMapper.selectById(taskId);
            IncidentDO inc = t == null ? null : incidentMapper.selectById(t.getIncidentId());
            return buildReplayedCancellationResponse(actor, inc, taskId, mode, byConf.get());
        }
        auditTrailService.recordAttempt(
                traceId,
                actor.accountId(),
                null,
                operation,
                taskId,
                request.confirmationId(),
                "REJECTED",
                ErrorCode.VERSION_CONFLICT);
        throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "并发任务撤销冲突，请刷新后核对状态");
    }

    private ExecuteTaskCancellationResponse buildReplayedCancellationResponse(
            AuthenticatedActor actor,
            IncidentDO incident,
            UUID taskId,
            String mode,
            CommandReceiptRecord receipt) {
        TaskDetailResponse detail = taskDispatchService.getTaskDetail(actor, taskId);
        IncidentRequirementRow reqRow = requirementMapper.selectRowById(detail.requirementId());
        long incVersion = incident == null || incident.getVersion() == null ? 1L : incident.getVersion();
        return new ExecuteTaskCancellationResponse(
                true,
                receipt.receiptId(),
                receipt.confirmationId(),
                mode,
                incVersion,
                formatUtc(receipt.executedAt()),
                detail,
                toRequirementVo(reqRow, List.of()));
    }

    private SubmitTaskFeedbackResponse buildReplayedFeedbackResponse(
            AuthenticatedActor actor, UUID taskId, CommandReceiptRecord receipt) {
        TaskFeedbackVO feedbackVo = loadFeedbackVo(receipt.resultRef());
        TaskDetailResponse detail = taskDispatchService.getTaskDetail(actor, taskId);
        return new SubmitTaskFeedbackResponse(true, feedbackVo, detail);
    }

    private ReviewTaskResponse buildReplayedReviewResponse(
            AuthenticatedActor actor, UUID taskId, CommandReceiptRecord receipt) {
        TaskReviewRow reviewRow = reviewMapper.selectRowById(receipt.resultRef());
        TaskDetailResponse detail = taskDispatchService.getTaskDetail(actor, taskId);
        return new ReviewTaskResponse(true, toReviewVo(reviewRow), detail);
    }

    private TaskFeedbackVO loadFeedbackVo(UUID feedbackId) {
        TaskFeedbackRow row = feedbackMapper.selectRowById(feedbackId);
        if (row == null) {
            throw new IllegalStateException("Task feedback not found: " + feedbackId);
        }
        List<ReportAttachmentVO> attachments =
                feedbackMapper.selectAttachmentsByFeedbackId(feedbackId).stream()
                        .map(TaskLifecycleService::toFeedbackAttachmentVo)
                        .toList();
        TaskReviewRow reviewRow = reviewMapper.selectRowByFeedbackId(feedbackId);
        return new TaskFeedbackVO(
                row.getFeedbackId(),
                row.getTaskId(),
                row.getAuthorId(),
                row.getAuthorName(),
                row.getKind(),
                row.getContent(),
                row.getAssignmentVersion() == null ? 1L : row.getAssignmentVersion(),
                row.getTaskVersion() == null ? 1L : row.getTaskVersion(),
                formatUtc(row.getSubmittedAt()),
                attachments,
                reviewRow == null ? null : toReviewVo(reviewRow));
    }

    static ReportAttachmentVO toFeedbackAttachmentVo(FeedbackAttachmentRow row) {
        return new ReportAttachmentVO(
                row.getFileId(),
                row.getOriginalFilename(),
                row.getMediaType(),
                row.getSize() == null ? 0L : row.getSize(),
                formatUtc(row.getCreatedAt()));
    }

    static TaskReviewVO toReviewVo(TaskReviewRow row) {
        return new TaskReviewVO(
                row.getReviewId(),
                row.getTaskId(),
                row.getFeedbackId(),
                row.getAdminId(),
                row.getAdminName(),
                row.getResult(),
                row.getReason(),
                formatUtc(row.getReviewedAt()));
    }

    static IncidentRequirementVO toRequirementVo(
            IncidentRequirementRow row, List<TaskViewRow> tasksForIncident) {
        UUID activeTaskId = null;
        String activeTaskStatus = null;
        UUID acceptedTaskId = null;
        for (TaskViewRow t : tasksForIncident) {
            if (!row.getRequirementId().equals(t.getRequirementId())) {
                continue;
            }
            if (!"CANCELLED".equals(t.getStatus())) {
                activeTaskId = t.getTaskId();
                activeTaskStatus = t.getStatus();
            }
            if ("ACCEPTED".equals(t.getStatus())) {
                acceptedTaskId = t.getTaskId();
            }
        }
        return new IncidentRequirementVO(
                row.getRequirementId(),
                row.getIncidentId(),
                row.getDescription(),
                Boolean.TRUE.equals(row.getRequired()),
                row.getWaivedAt() != null,
                row.getWaivedAt() == null ? null : formatUtc(row.getWaivedAt()),
                row.getWaiverReason(),
                row.getWaivedBy(),
                row.getWaivedByName(),
                row.getWaiverConfirmationId(),
                activeTaskId,
                activeTaskStatus,
                acceptedTaskId);
    }

    private List<UUID> normalizeAndValidateFeedbackAttachments(
            AuthenticatedActor actor, List<UUID> rawIds) {
        if (rawIds == null || rawIds.isEmpty()) {
            return List.of();
        }
        Set<UUID> dedup = new LinkedHashSet<>();
        for (UUID id : rawIds) {
            if (id != null) {
                dedup.add(id);
            }
        }
        if (dedup.size() > 10) {
            throw BizException.validationError("单次反馈最多关联 10 个附件");
        }
        List<UUID> result = new ArrayList<>(dedup.size());
        for (UUID fileId : dedup) {
            FileAssetSnapshot asset =
                    fileAssetService
                            .findSnapshot(fileId)
                            .orElseThrow(() -> BizException.notFound("反馈附件不存在: " + fileId));
            if (!FileAssetService.VALIDATION_STATUS_PASSED.equals(asset.validationStatus())) {
                throw BizException.validationError("反馈附件未通过安全校验: " + fileId);
            }
            if (asset.purpose() != FilePurpose.FEEDBACK_ATTACHMENT) {
                throw BizException.validationError("反馈附件用途必须为 FEEDBACK_ATTACHMENT");
            }
            if (!actor.accountId().equals(asset.uploaderId())) {
                throw BizException.notFound("反馈附件不存在或无权关联: " + fileId);
            }
            result.add(fileId);
        }
        return List.copyOf(result);
    }

    private static String normalizeFeedbackKind(String raw) {
        String normalized = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!VALID_FEEDBACK_KINDS.contains(normalized)) {
            throw BizException.validationError("反馈类型 kind 必须为 PROGRESS 或 FINAL_RESULT");
        }
        return normalized;
    }

    private static String normalizeReviewResult(String raw) {
        String normalized = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!VALID_REVIEW_RESULTS.contains(normalized)) {
            throw BizException.validationError("验收结果 result 必须为 ACCEPT 或 REJECT");
        }
        return normalized;
    }

    private static String normalizeCancelMode(String raw) {
        String normalized = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!ActionDraftService.ACTION_CANCEL_TASK.equals(normalized)
                && !ActionDraftService.ACTION_CANCEL_AND_WAIVE.equals(normalized)) {
            throw BizException.validationError("撤销模式 mode 必须为 CANCEL_TASK 或 CANCEL_AND_WAIVE");
        }
        return normalized;
    }

    private static String normalizeOptionalKey(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() > 128) {
            throw BizException.validationError("Idempotency-Key 长度不能超过 128 字符");
        }
        return trimmed;
    }

    private static String requireIdempotencyKey(String raw, String missingMsg) {
        String key = normalizeOptionalKey(raw);
        if (key == null) {
            throw BizException.validationError(missingMsg);
        }
        return key;
    }

    private static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static String computeFeedbackDigest(
            UUID taskId,
            String kind,
            String content,
            Long expectedTaskVersion,
            List<UUID> attachmentIds) {
        return TokenDigester.sha256Hex(
                "TASK_FEEDBACK:v1|"
                        + taskId
                        + "|"
                        + kind
                        + "|"
                        + expectedTaskVersion
                        + "|"
                        + content
                        + "|"
                        + attachmentIds.stream().map(UUID::toString).reduce((a, b) -> a + "," + b).orElse(""));
    }

    private static String computeReviewDigest(
            UUID taskId,
            UUID feedbackId,
            String result,
            String reason,
            Long expectedTaskVersion) {
        return TokenDigester.sha256Hex(
                "TASK_REVIEW:v1|"
                        + taskId
                        + "|"
                        + feedbackId
                        + "|"
                        + result
                        + "|"
                        + expectedTaskVersion
                        + "|"
                        + (reason == null ? "" : reason));
    }

    private static String computeCancellationDigest(
            UUID taskId,
            String mode,
            UUID confirmationId,
            Long expectedIncidentVersion,
            Long expectedTaskVersion,
            String waiverReason) {
        return TokenDigester.sha256Hex(
                "TASK_CANCEL:v1|"
                        + taskId
                        + "|"
                        + mode
                        + "|"
                        + confirmationId
                        + "|"
                        + expectedIncidentVersion
                        + "|"
                        + expectedTaskVersion
                        + "|"
                        + (waiverReason == null ? "" : waiverReason));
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
