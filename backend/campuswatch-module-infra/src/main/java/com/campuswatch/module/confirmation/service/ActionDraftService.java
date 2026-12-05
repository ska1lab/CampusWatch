package com.campuswatch.module.confirmation.service;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.common.security.TokenDigester;
import com.campuswatch.module.confirmation.controller.vo.ActionConfirmationResponse;
import com.campuswatch.module.confirmation.controller.vo.ActionDraftListResponse;
import com.campuswatch.module.confirmation.controller.vo.ActionDraftResponse;
import com.campuswatch.module.confirmation.controller.vo.ActionDraftSummaryVO;
import com.campuswatch.module.confirmation.controller.vo.AudiencePreviewVO;
import com.campuswatch.module.confirmation.controller.vo.CommandReceiptSummaryVO;
import com.campuswatch.module.confirmation.controller.vo.ConfirmActionDraftRequest;
import com.campuswatch.module.confirmation.controller.vo.CreateActionDraftRequest;
import com.campuswatch.module.confirmation.controller.vo.CreateDraftRevisionRequest;
import com.campuswatch.module.confirmation.controller.vo.DismissActionDraftRequest;
import com.campuswatch.module.confirmation.controller.vo.DraftCitationInputVO;
import com.campuswatch.module.confirmation.controller.vo.DraftCitationVO;
import com.campuswatch.module.confirmation.controller.vo.DraftRevisionVO;
import com.campuswatch.module.confirmation.controller.vo.NoticeDraftPayloadVO;
import com.campuswatch.module.confirmation.controller.vo.ReviewedNoticeSnapshotVO;
import com.campuswatch.module.confirmation.controller.vo.ReviewedRiskSnapshotVO;
import com.campuswatch.module.confirmation.controller.vo.ReviewedTaskDispatchItemVO;
import com.campuswatch.module.confirmation.controller.vo.ReviewedTaskDispatchSnapshotVO;
import com.campuswatch.module.confirmation.controller.vo.RiskBasisRefVO;
import com.campuswatch.module.confirmation.controller.vo.RiskDecisionDraftPayloadVO;
import com.campuswatch.module.confirmation.controller.vo.TaskDispatchDraftPayloadVO;
import com.campuswatch.module.confirmation.controller.vo.TaskDraftItemVO;
import com.campuswatch.module.confirmation.dal.ActionConfirmationMapper;
import com.campuswatch.module.confirmation.dal.ActionDraftMapper;
import com.campuswatch.module.confirmation.dal.DraftCitationMapper;
import com.campuswatch.module.confirmation.dal.DraftRevisionMapper;
import com.campuswatch.module.confirmation.dal.dataobject.ActionConfirmationDO;
import com.campuswatch.module.confirmation.dal.dataobject.ActionDraftDO;
import com.campuswatch.module.confirmation.dal.dataobject.DraftCitationDO;
import com.campuswatch.module.confirmation.dal.dataobject.DraftRevisionDO;
import com.campuswatch.module.confirmation.service.ClauseValidityLookupPort.ClauseValiditySnapshot;
import com.campuswatch.module.identity.controller.vo.CampusResponderVO;
import com.campuswatch.module.identity.service.CampusDirectoryService;
import com.campuswatch.module.identity.service.CampusDirectoryService.AccountEligibilitySnapshot;
import com.campuswatch.module.identity.service.IdentityAuthorizationService;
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
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Manages manual and assistant action drafts, append-only revisions, draft citations with
 * material-revision invalidation guards, dismissals, human confirmations, and live staleness checks
 * across PUBLISH_NOTICE, SET_RISK_LEVEL, and DISPATCH_TASKS actions. Never mutates formal target
 * domain tables directly.
 */
@Service
public class ActionDraftService {

    public static final String ORIGIN_MANUAL = "MANUAL";
    public static final String ORIGIN_ASSISTANT = "ASSISTANT";
    public static final String ACTION_SET_RISK_LEVEL = "SET_RISK_LEVEL";
    public static final String ACTION_DISPATCH_TASKS = "DISPATCH_TASKS";
    public static final String STATUS_DRAFT = "DRAFT";
    public static final String STATUS_CONFIRMED = "CONFIRMED";
    public static final String STATUS_EXECUTED = "EXECUTED";
    public static final String STATUS_DISMISSED = "DISMISSED";

    public static final String CONF_PENDING = "PENDING";
    public static final String CONF_EXECUTED = "EXECUTED";
    public static final String CONF_STALE = "STALE";

    public static final Set<String> VALID_RISK_LEVELS = Set.of("LOW", "MEDIUM", "HIGH");
    private static final Set<String> VALID_DRAFT_STATUSES =
            Set.of(STATUS_DRAFT, STATUS_CONFIRMED, STATUS_EXECUTED, STATUS_DISMISSED);
    private static final Set<String> VALID_ORIGINS = Set.of(ORIGIN_MANUAL, ORIGIN_ASSISTANT);
    private static final Set<String> VALID_TASK_MODES = Set.of("NEW");

    private static final String OP_CREATE_DRAFT = "CREATE_ACTION_DRAFT";
    private static final String OP_CONFIRM_DRAFT = "CONFIRM_ACTION_DRAFT";
    private static final String OP_DISMISS_DRAFT = "DISMISS_ACTION_DRAFT";

    private final ActionDraftMapper actionDraftMapper;
    private final DraftRevisionMapper draftRevisionMapper;
    private final DraftCitationMapper draftCitationMapper;
    private final ActionConfirmationMapper actionConfirmationMapper;
    private final NoticeAudienceResolver audienceResolver;
    private final ObjectProvider<RiskTargetLookupPort> riskTargetLookupProvider;
    private final ObjectProvider<ClauseValidityLookupPort> clauseValidityLookupProvider;
    private final CampusDirectoryService campusDirectoryService;
    private final IdentityAuthorizationService identityAuthorizationService;
    private final CommandReceiptService commandReceiptService;
    private final AuditTrailService auditTrailService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public ActionDraftService(
            ActionDraftMapper actionDraftMapper,
            DraftRevisionMapper draftRevisionMapper,
            DraftCitationMapper draftCitationMapper,
            ActionConfirmationMapper actionConfirmationMapper,
            NoticeAudienceResolver audienceResolver,
            ObjectProvider<RiskTargetLookupPort> riskTargetLookupProvider,
            ObjectProvider<ClauseValidityLookupPort> clauseValidityLookupProvider,
            CampusDirectoryService campusDirectoryService,
            IdentityAuthorizationService identityAuthorizationService,
            CommandReceiptService commandReceiptService,
            AuditTrailService auditTrailService,
            ObjectMapper objectMapper,
            Clock clock) {
        this.actionDraftMapper = actionDraftMapper;
        this.draftRevisionMapper = draftRevisionMapper;
        this.draftCitationMapper = draftCitationMapper;
        this.actionConfirmationMapper = actionConfirmationMapper;
        this.audienceResolver = audienceResolver;
        this.riskTargetLookupProvider = riskTargetLookupProvider;
        this.clauseValidityLookupProvider = clauseValidityLookupProvider;
        this.campusDirectoryService = campusDirectoryService;
        this.identityAuthorizationService = identityAuthorizationService;
        this.commandReceiptService = commandReceiptService;
        this.auditTrailService = auditTrailService;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public record DraftCreationResult(ActionDraftResponse response, boolean replayed) {}

    public record ConfirmationCreationResult(
            ActionConfirmationResponse response, boolean replayed) {}

    public ActionDraftListResponse listDrafts(
            AuthenticatedActor actor,
            String actionType,
            String status,
            String origin,
            UUID targetRef,
            UUID campusId,
            int page,
            int size) {
        identityAuthorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        if (page < 1 || size < 1 || size > 100) {
            throw BizException.validationError("分页参数无效：page >= 1，size 须在 1–100 之间");
        }
        if (campusId != null && !actor.hasCampusGrant(campusId)) {
            throw BizException.forbidden("当前管理员未获该校区的管理授权");
        }

        String normalizedActionType =
                actionType == null || actionType.isBlank() ? null : normalizeActionType(actionType);
        String normalizedStatus = normalizeOptionalStatus(status);
        String normalizedOrigin = normalizeOptionalOrigin(origin);

        List<ActionDraftDO> rawDrafts =
                actionDraftMapper.selectDraftsFiltered(
                        normalizedActionType, normalizedStatus, normalizedOrigin, targetRef);

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        List<ActionDraftSummaryVO> visible = new ArrayList<>();
        for (ActionDraftDO draft : rawDrafts) {
            DraftRevisionDO latestRev =
                    draftRevisionMapper.selectByDraftIdAndRevisionNo(
                            draft.getId(), draft.getCurrentRevisionNo());
            if (latestRev == null) {
                continue;
            }
            Optional<List<UUID>> campusesOpt = resolveDraftCampuses(draft, latestRev);
            if (campusesOpt.isEmpty()) {
                continue;
            }
            List<UUID> draftCampuses = campusesOpt.get();
            if (!hasAllCampusGrants(actor, draftCampuses)) {
                continue;
            }
            if (campusId != null && !draftCampuses.contains(campusId)) {
                continue;
            }
            List<DraftCitationVO> citations =
                    evaluateCitations(draft.getId(), draft.getCurrentRevisionNo(), now);
            boolean hasInvalid = citations.stream().anyMatch(c -> c.isCritical() && !c.validNow());
            visible.add(
                    new ActionDraftSummaryVO(
                            draft.getId(),
                            draft.getSourceRunId(),
                            draft.getOrigin(),
                            draft.getActionType(),
                            draft.getTargetRef(),
                            draft.getStatus(),
                            draft.getCurrentRevisionNo(),
                            draft.getAuthorId(),
                            summarizeDraftTitle(draft.getActionType(), latestRev.getPayload()),
                            citations.size(),
                            hasInvalid,
                            formatUtc(draft.getCreatedAt()),
                            formatUtc(draft.getUpdatedAt())));
        }

        long total = visible.size();
        int fromIndex = Math.min((page - 1) * size, visible.size());
        int toIndex = Math.min(fromIndex + size, visible.size());
        return new ActionDraftListResponse(page, size, total, visible.subList(fromIndex, toIndex));
    }

    @Transactional
    public DraftCreationResult createDraft(
            AuthenticatedActor actor,
            CreateActionDraftRequest request,
            String idempotencyKey,
            String traceId) {
        identityAuthorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);

        String actionType = normalizeActionType(request.actionType());
        if (ACTION_SET_RISK_LEVEL.equals(actionType)) {
            return createRiskDecisionDraft(actor, request, idempotencyKey, traceId);
        }
        if (ACTION_DISPATCH_TASKS.equals(actionType)) {
            return createTaskDispatchDraft(
                    actor, request, ORIGIN_MANUAL, null, idempotencyKey, traceId);
        }
        return createNoticeDraft(actor, request, ORIGIN_MANUAL, null, idempotencyKey, traceId);
    }

    /**
     * Internal service entry point invoked by the read-only assistant module to persist an
     * ASSISTANT-origin draft without writing to any formal notice or task tables.
     */
    @Transactional
    public ActionDraftResponse createAssistantDraft(
            AuthenticatedActor actor,
            UUID sourceRunId,
            String actionType,
            UUID targetRef,
            Object payloadObject,
            String editReason,
            List<DraftCitationInputVO> citations,
            String traceId) {
        identityAuthorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        String normalizedType = normalizeActionType(actionType);
        JsonNode payloadNode = objectMapper.valueToTree(payloadObject);
        CreateActionDraftRequest request =
                new CreateActionDraftRequest(
                        normalizedType, targetRef, payloadNode, editReason, citations);
        if (ACTION_DISPATCH_TASKS.equals(normalizedType)) {
            return createTaskDispatchDraft(
                            actor, request, ORIGIN_ASSISTANT, sourceRunId, null, traceId)
                    .response();
        }
        if (NoticeAudienceResolver.ACTION_PUBLISH_NOTICE.equals(normalizedType)) {
            return createNoticeDraft(actor, request, ORIGIN_ASSISTANT, sourceRunId, null, traceId)
                    .response();
        }
        throw BizException.validationError("智能体仅允许生成通知草案或任务派发草案");
    }

    private DraftCreationResult createNoticeDraft(
            AuthenticatedActor actor,
            CreateActionDraftRequest request,
            String origin,
            UUID sourceRunId,
            String idempotencyKey,
            String traceId) {
        NoticeDraftPayloadVO rawPayload = convertNoticePayload(request.payload());
        NoticeDraftPayloadVO normalized = audienceResolver.normalizeAndValidatePayload(rawPayload);
        audienceResolver.requireExistingCampuses(normalized.campusIds());
        requireAuthorizedCampusesWithAttempt(
                actor, normalized.campusIds(), OP_CREATE_DRAFT, null, null, traceId);

        List<DraftCitationInputVO> normalizedCitations =
                normalizeCitationInputs(request.citations());

        String normalizedKey = normalizeOptionalKey(idempotencyKey);
        String editReason = normalizeOptionalReason(request.editReason());
        String requestDigest =
                computeDraftRequestDigest(
                        NoticeAudienceResolver.ACTION_PUBLISH_NOTICE,
                        null,
                        normalized,
                        editReason,
                        normalizedCitations);

        if (normalizedKey != null) {
            Optional<CommandReceiptRecord> existing =
                    commandReceiptService.findByActorOperationAndKey(
                            actor.accountId(), OP_CREATE_DRAFT, normalizedKey);
            if (existing.isPresent()) {
                CommandReceiptRecord receipt = existing.get();
                if (!requestDigest.equals(receipt.requestDigest())) {
                    auditTrailService.recordAttempt(
                            traceId,
                            actor.accountId(),
                            singleCampusOrNull(normalized.campusIds()),
                            OP_CREATE_DRAFT,
                            receipt.resultRef(),
                            null,
                            "REJECTED",
                            ErrorCode.IDEMPOTENCY_CONFLICT);
                    throw BizException.conflict(
                            ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的草案内容");
                }
                return new DraftCreationResult(getDraft(actor, receipt.resultRef()), true);
            }
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        UUID draftId = UUID.randomUUID();
        UUID reservedNoticeId = UUID.randomUUID();

        ActionDraftDO draft = new ActionDraftDO();
        draft.setId(draftId);
        draft.setAuthorId(actor.accountId());
        draft.setSourceRunId(sourceRunId);
        draft.setOrigin(origin);
        draft.setActionType(NoticeAudienceResolver.ACTION_PUBLISH_NOTICE);
        draft.setTargetRef(reservedNoticeId);
        draft.setStatus(STATUS_DRAFT);
        draft.setCurrentRevisionNo(1);
        draft.setVersion(1L);
        draft.setCreatedAt(now);
        draft.setUpdatedAt(now);
        actionDraftMapper.insertDraft(draft);

        DraftRevisionDO revision = new DraftRevisionDO();
        revision.setDraftId(draftId);
        revision.setRevisionNo(1);
        revision.setPayload(writeJson(normalized));
        revision.setEditorId(actor.accountId());
        revision.setEditReason(editReason);
        revision.setCreatedAt(now);
        draftRevisionMapper.insertRevision(revision);

        persistDraftCitations(draftId, 1, normalizedCitations, now);

        if (normalizedKey != null) {
            commandReceiptService.recordReceipt(
                    actor.accountId(),
                    OP_CREATE_DRAFT,
                    normalizedKey,
                    requestDigest,
                    null,
                    draftId,
                    writeJson(Map.of("draftId", draftId, "targetRef", reservedNoticeId)),
                    now);
        }

        return new DraftCreationResult(buildDraftResponse(actor, draft, List.of(revision)), false);
    }

    private DraftCreationResult createRiskDecisionDraft(
            AuthenticatedActor actor,
            CreateActionDraftRequest request,
            String idempotencyKey,
            String traceId) {
        UUID incidentId = request.targetRef();
        if (incidentId == null) {
            throw BizException.validationError("SET_RISK_LEVEL 草案必须提供 targetRef（事件 ID）");
        }
        RiskIncidentTargetSnapshot incident = requireVisibleIncident(actor, incidentId, traceId);
        if ("CLOSED".equals(incident.phase())) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "已结案事件不可再拟定风险定级或调级草案");
        }

        RiskDecisionDraftPayloadVO normalized = normalizeAndValidateRiskPayload(request.payload());
        List<DraftCitationInputVO> normalizedCitations =
                normalizeCitationInputs(request.citations());
        String normalizedKey = normalizeOptionalKey(idempotencyKey);
        String editReason = normalizeOptionalReason(request.editReason());
        String requestDigest =
                computeDraftRequestDigest(
                        ACTION_SET_RISK_LEVEL,
                        incidentId,
                        normalized,
                        editReason,
                        normalizedCitations);

        if (normalizedKey != null) {
            Optional<CommandReceiptRecord> existing =
                    commandReceiptService.findByActorOperationAndKey(
                            actor.accountId(), OP_CREATE_DRAFT, normalizedKey);
            if (existing.isPresent()) {
                CommandReceiptRecord receipt = existing.get();
                if (!requestDigest.equals(receipt.requestDigest())) {
                    auditTrailService.recordAttempt(
                            traceId,
                            actor.accountId(),
                            incident.campusId(),
                            OP_CREATE_DRAFT,
                            incidentId,
                            null,
                            "REJECTED",
                            ErrorCode.IDEMPOTENCY_CONFLICT);
                    throw BizException.conflict(
                            ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的草案内容");
                }
                return new DraftCreationResult(getDraft(actor, receipt.resultRef()), true);
            }
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        UUID draftId = UUID.randomUUID();

        ActionDraftDO draft = new ActionDraftDO();
        draft.setId(draftId);
        draft.setAuthorId(actor.accountId());
        draft.setSourceRunId(null);
        draft.setOrigin(ORIGIN_MANUAL);
        draft.setActionType(ACTION_SET_RISK_LEVEL);
        draft.setTargetRef(incidentId);
        draft.setStatus(STATUS_DRAFT);
        draft.setCurrentRevisionNo(1);
        draft.setVersion(1L);
        draft.setCreatedAt(now);
        draft.setUpdatedAt(now);
        actionDraftMapper.insertDraft(draft);

        DraftRevisionDO revision = new DraftRevisionDO();
        revision.setDraftId(draftId);
        revision.setRevisionNo(1);
        revision.setPayload(writeJson(normalized));
        revision.setEditorId(actor.accountId());
        revision.setEditReason(editReason);
        revision.setCreatedAt(now);
        draftRevisionMapper.insertRevision(revision);

        persistDraftCitations(draftId, 1, normalizedCitations, now);

        if (normalizedKey != null) {
            commandReceiptService.recordReceipt(
                    actor.accountId(),
                    OP_CREATE_DRAFT,
                    normalizedKey,
                    requestDigest,
                    null,
                    draftId,
                    writeJson(Map.of("draftId", draftId, "targetRef", incidentId)),
                    now);
        }

        return new DraftCreationResult(buildDraftResponse(actor, draft, List.of(revision)), false);
    }

    private DraftCreationResult createTaskDispatchDraft(
            AuthenticatedActor actor,
            CreateActionDraftRequest request,
            String origin,
            UUID sourceRunId,
            String idempotencyKey,
            String traceId) {
        UUID incidentId = request.targetRef();
        if (incidentId == null) {
            throw BizException.validationError("DISPATCH_TASKS 草案必须提供 targetRef（事件 ID）");
        }
        RiskIncidentTargetSnapshot incident = requireVisibleIncident(actor, incidentId, traceId);
        if ("CLOSED".equals(incident.phase())) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "已结案事件不可拟定任务派发草案");
        }

        TaskDispatchDraftPayloadVO normalized =
                normalizeAndValidateTaskDispatchPayload(request.payload());
        List<DraftCitationInputVO> normalizedCitations =
                normalizeCitationInputs(request.citations());

        String normalizedKey = normalizeOptionalKey(idempotencyKey);
        String editReason = normalizeOptionalReason(request.editReason());
        String requestDigest =
                computeDraftRequestDigest(
                        ACTION_DISPATCH_TASKS,
                        incidentId,
                        normalized,
                        editReason,
                        normalizedCitations);

        if (normalizedKey != null) {
            Optional<CommandReceiptRecord> existing =
                    commandReceiptService.findByActorOperationAndKey(
                            actor.accountId(), OP_CREATE_DRAFT, normalizedKey);
            if (existing.isPresent()) {
                CommandReceiptRecord receipt = existing.get();
                if (!requestDigest.equals(receipt.requestDigest())) {
                    auditTrailService.recordAttempt(
                            traceId,
                            actor.accountId(),
                            incident.campusId(),
                            OP_CREATE_DRAFT,
                            incidentId,
                            null,
                            "REJECTED",
                            ErrorCode.IDEMPOTENCY_CONFLICT);
                    throw BizException.conflict(
                            ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的草案内容");
                }
                return new DraftCreationResult(getDraft(actor, receipt.resultRef()), true);
            }
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        UUID draftId = UUID.randomUUID();

        ActionDraftDO draft = new ActionDraftDO();
        draft.setId(draftId);
        draft.setAuthorId(actor.accountId());
        draft.setSourceRunId(sourceRunId);
        draft.setOrigin(origin);
        draft.setActionType(ACTION_DISPATCH_TASKS);
        draft.setTargetRef(incidentId);
        draft.setStatus(STATUS_DRAFT);
        draft.setCurrentRevisionNo(1);
        draft.setVersion(1L);
        draft.setCreatedAt(now);
        draft.setUpdatedAt(now);
        actionDraftMapper.insertDraft(draft);

        DraftRevisionDO revision = new DraftRevisionDO();
        revision.setDraftId(draftId);
        revision.setRevisionNo(1);
        revision.setPayload(writeJson(normalized));
        revision.setEditorId(actor.accountId());
        revision.setEditReason(editReason);
        revision.setCreatedAt(now);
        draftRevisionMapper.insertRevision(revision);

        persistDraftCitations(draftId, 1, normalizedCitations, now);

        if (normalizedKey != null) {
            commandReceiptService.recordReceipt(
                    actor.accountId(),
                    OP_CREATE_DRAFT,
                    normalizedKey,
                    requestDigest,
                    null,
                    draftId,
                    writeJson(Map.of("draftId", draftId, "targetRef", incidentId)),
                    now);
        }

        return new DraftCreationResult(buildDraftResponse(actor, draft, List.of(revision)), false);
    }

    public ActionDraftResponse getDraft(AuthenticatedActor actor, UUID draftId) {
        identityAuthorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        ActionDraftDO draft = actionDraftMapper.selectById(draftId);
        if (draft == null) {
            throw BizException.notFound("草案不存在");
        }
        List<DraftRevisionDO> revisions = draftRevisionMapper.selectByDraftId(draftId);
        if (revisions.isEmpty()) {
            throw BizException.notFound("草案修订记录不存在");
        }
        if (isIncidentScopedAction(draft.getActionType())) {
            requireVisibleIncident(actor, draft.getTargetRef(), null);
        } else {
            NoticeDraftPayloadVO currentPayload =
                    readNoticePayload(revisions.get(revisions.size() - 1).getPayload());
            if (!hasAllCampusGrants(actor, currentPayload.campusIds())) {
                throw BizException.notFound("草案不存在或不在当前管理校区范围内");
            }
        }
        return buildDraftResponse(actor, draft, revisions);
    }

    @Transactional
    public ActionDraftResponse addRevision(
            AuthenticatedActor actor,
            UUID draftId,
            CreateDraftRevisionRequest request,
            String traceId) {
        identityAuthorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        ActionDraftDO draft = actionDraftMapper.selectByIdForUpdate(draftId);
        if (draft == null) {
            throw BizException.notFound("草案不存在");
        }
        List<DraftRevisionDO> existingRevisions = draftRevisionMapper.selectByDraftId(draftId);
        if (existingRevisions.isEmpty()) {
            throw BizException.notFound("草案修订记录不存在");
        }

        if (isIncidentScopedAction(draft.getActionType())) {
            RiskIncidentTargetSnapshot incident =
                    requireVisibleIncident(actor, draft.getTargetRef(), traceId);
            if ("CLOSED".equals(incident.phase())) {
                throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "事件已结案，无法继续修订草案");
            }
        } else {
            NoticeDraftPayloadVO previousPayload =
                    readNoticePayload(
                            existingRevisions.get(existingRevisions.size() - 1).getPayload());
            if (!hasAllCampusGrants(actor, previousPayload.campusIds())) {
                throw BizException.notFound("草案不存在或不在当前管理校区范围内");
            }
        }

        if (STATUS_EXECUTED.equals(draft.getStatus()) || STATUS_DISMISSED.equals(draft.getStatus())) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "草案已执行或已驳回，无法继续修订");
        }
        if (!request.expectedRevisionNo().equals(draft.getCurrentRevisionNo())) {
            throw BizException.conflict(
                    ErrorCode.VERSION_CONFLICT,
                    "草案修订版本冲突：当前最新版本为 " + draft.getCurrentRevisionNo());
        }

        String serializedPayload;
        if (ACTION_SET_RISK_LEVEL.equals(draft.getActionType())) {
            RiskDecisionDraftPayloadVO normalized =
                    normalizeAndValidateRiskPayload(request.payload());
            serializedPayload = writeJson(normalized);
        } else if (ACTION_DISPATCH_TASKS.equals(draft.getActionType())) {
            TaskDispatchDraftPayloadVO normalized =
                    normalizeAndValidateTaskDispatchPayload(request.payload());
            serializedPayload = writeJson(normalized);
        } else {
            NoticeDraftPayloadVO normalized =
                    audienceResolver.normalizeAndValidatePayload(
                            convertNoticePayload(request.payload()));
            audienceResolver.requireExistingCampuses(normalized.campusIds());
            requireAuthorizedCampusesWithAttempt(
                    actor,
                    normalized.campusIds(),
                    "REVISE_ACTION_DRAFT",
                    draft.getTargetRef(),
                    null,
                    traceId);
            serializedPayload = writeJson(normalized);
        }

        int previousRevisionNo = draft.getCurrentRevisionNo();
        int newRevisionNo = previousRevisionNo + 1;
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        DraftRevisionDO revision = new DraftRevisionDO();
        revision.setDraftId(draftId);
        revision.setRevisionNo(newRevisionNo);
        revision.setPayload(serializedPayload);
        revision.setEditorId(actor.accountId());
        revision.setEditReason(normalizeOptionalReason(request.editReason()));
        revision.setCreatedAt(now);
        draftRevisionMapper.insertRevision(revision);

        if (request.citations() != null) {
            List<DraftCitationInputVO> normalizedCitations =
                    normalizeCitationInputs(request.citations());
            persistDraftCitations(draftId, newRevisionNo, normalizedCitations, now);
        } else {
            copyCitationsToRevision(draftId, previousRevisionNo, newRevisionNo, now);
        }

        int updated =
                actionDraftMapper.advanceRevision(
                        draftId, previousRevisionNo, newRevisionNo, STATUS_DRAFT, now);
        if (updated != 1) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "草案并发修订冲突，请刷新后重试");
        }

        draft.setCurrentRevisionNo(newRevisionNo);
        draft.setStatus(STATUS_DRAFT);
        draft.setUpdatedAt(now);
        List<DraftRevisionDO> allRevisions = new ArrayList<>(existingRevisions);
        allRevisions.add(revision);
        return buildDraftResponse(actor, draft, allRevisions);
    }

    @Transactional
    public ActionDraftResponse dismissDraft(
            AuthenticatedActor actor,
            UUID draftId,
            DismissActionDraftRequest request,
            String traceId) {
        identityAuthorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        ActionDraftDO draft = actionDraftMapper.selectByIdForUpdate(draftId);
        if (draft == null) {
            throw BizException.notFound("草案不存在");
        }
        List<DraftRevisionDO> revisions = draftRevisionMapper.selectByDraftId(draftId);
        if (revisions.isEmpty()) {
            throw BizException.notFound("草案修订记录不存在");
        }

        UUID auditCampusId;
        UUID auditIncidentId = null;
        if (isIncidentScopedAction(draft.getActionType())) {
            RiskIncidentTargetSnapshot incident =
                    requireVisibleIncident(actor, draft.getTargetRef(), traceId);
            auditCampusId = incident.campusId();
            auditIncidentId = incident.incidentId();
        } else {
            NoticeDraftPayloadVO currentPayload =
                    readNoticePayload(revisions.get(revisions.size() - 1).getPayload());
            if (!hasAllCampusGrants(actor, currentPayload.campusIds())) {
                throw BizException.notFound("草案不存在或不在当前管理校区范围内");
            }
            auditCampusId = singleCampusOrNull(currentPayload.campusIds());
        }

        if (STATUS_EXECUTED.equals(draft.getStatus()) || STATUS_DISMISSED.equals(draft.getStatus())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    auditCampusId,
                    OP_DISMISS_DRAFT,
                    draftId,
                    null,
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "草案已执行或已驳回，无法重复驳回");
        }
        if (!request.expectedRevisionNo().equals(draft.getCurrentRevisionNo())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    auditCampusId,
                    OP_DISMISS_DRAFT,
                    draftId,
                    null,
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(
                    ErrorCode.VERSION_CONFLICT,
                    "草案修订版本冲突：当前最新版本为 " + draft.getCurrentRevisionNo());
        }

        String reason = request.reason().trim();
        if (reason.isEmpty() || reason.length() > 500) {
            throw BizException.validationError("驳回理由 reason 长度必须为 1–500 字符");
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        String previousStatus = draft.getStatus();
        int updated =
                actionDraftMapper.markDismissed(
                        draftId, draft.getCurrentRevisionNo(), actor.accountId(), now, reason);
        if (updated != 1) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "草案并发状态冲突，请刷新后重试");
        }

        draft.setStatus(STATUS_DISMISSED);
        draft.setDismissedBy(actor.accountId());
        draft.setDismissedAt(now);
        draft.setDismissReason(reason);
        draft.setUpdatedAt(now);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("draftId", draftId.toString());
        details.put("actionType", draft.getActionType());
        details.put("origin", draft.getOrigin());
        details.put("revisionNo", draft.getCurrentRevisionNo());
        details.put("reason", reason);
        auditTrailService.recordFact(
                "CONFIRMATION",
                draftId,
                draft.getVersion() == null ? 2L : draft.getVersion() + 1L,
                1,
                "ACTION_DRAFT_DISMISSED",
                auditCampusId,
                actor.accountId(),
                now,
                previousStatus,
                STATUS_DISMISSED,
                auditIncidentId,
                null,
                null,
                "ADMIN",
                writeJson(details));

        return buildDraftResponse(actor, draft, revisions);
    }

    @Transactional
    public ConfirmationCreationResult confirmDraft(
            AuthenticatedActor actor,
            UUID draftId,
            ConfirmActionDraftRequest request,
            String idempotencyKey,
            String traceId) {
        identityAuthorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);

        String normalizedKey = normalizeOptionalKey(idempotencyKey);
        List<String> normalizedSelectedItems = normalizeSelectedItemIds(request.selectedItemIds());
        String requestDigest =
                TokenDigester.sha256Hex(
                        "CONFIRM:v2|"
                                + draftId
                                + "|"
                                + request.revisionNo()
                                + "|"
                                + request.expectedTargetVersion()
                                + "|"
                                + (request.reviewedAudienceDigest() == null
                                        ? ""
                                        : request.reviewedAudienceDigest().trim())
                                + "|"
                                + String.join(",", normalizedSelectedItems));

        if (normalizedKey != null) {
            Optional<CommandReceiptRecord> existing =
                    commandReceiptService.findByActorOperationAndKey(
                            actor.accountId(), OP_CONFIRM_DRAFT, normalizedKey);
            if (existing.isPresent()) {
                CommandReceiptRecord receipt = existing.get();
                if (!requestDigest.equals(receipt.requestDigest())) {
                    auditTrailService.recordAttempt(
                            traceId,
                            actor.accountId(),
                            null,
                            OP_CONFIRM_DRAFT,
                            draftId,
                            receipt.resultRef(),
                            "REJECTED",
                            ErrorCode.IDEMPOTENCY_CONFLICT);
                    throw BizException.conflict(
                            ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的确认请求");
                }
                return new ConfirmationCreationResult(
                        getConfirmation(actor, receipt.resultRef()), true);
            }
        }

        ActionDraftDO draft = actionDraftMapper.selectByIdForUpdate(draftId);
        if (draft == null) {
            throw BizException.notFound("草案不存在");
        }
        if (STATUS_EXECUTED.equals(draft.getStatus()) || STATUS_DISMISSED.equals(draft.getStatus())) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "草案已执行或已驳回，无法再次确认");
        }

        DraftRevisionDO revision =
                draftRevisionMapper.selectByDraftIdAndRevisionNo(draftId, request.revisionNo());
        if (revision == null) {
            throw BizException.notFound("指定的草案修订版本不存在");
        }

        if (ACTION_SET_RISK_LEVEL.equals(draft.getActionType())) {
            return confirmRiskDraft(
                    actor, draft, revision, request, normalizedKey, requestDigest, traceId);
        }
        if (ACTION_DISPATCH_TASKS.equals(draft.getActionType())) {
            return confirmTaskDispatchDraft(
                    actor,
                    draft,
                    revision,
                    request,
                    normalizedSelectedItems,
                    normalizedKey,
                    requestDigest,
                    traceId);
        }

        NoticeDraftPayloadVO payload = readNoticePayload(revision.getPayload());
        requireAuthorizedCampusesWithAttempt(
                actor,
                payload.campusIds(),
                OP_CONFIRM_DRAFT,
                draft.getTargetRef(),
                null,
                traceId);

        if (!request.revisionNo().equals(draft.getCurrentRevisionNo())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    singleCampusOrNull(payload.campusIds()),
                    OP_CONFIRM_DRAFT,
                    draft.getTargetRef(),
                    null,
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(
                    ErrorCode.STALE_CONFIRMATION,
                    "只能确认最新修订版本（当前版本 " + draft.getCurrentRevisionNo() + "）");
        }

        requireCriticalCitationsValid(
                actor,
                draft.getId(),
                request.revisionNo(),
                singleCampusOrNull(payload.campusIds()),
                draft.getTargetRef(),
                traceId);

        if (request.expectedTargetVersion() != 0L) {
            throw BizException.validationError("初始通知发布的 expectedTargetVersion 必须为 0");
        }

        AudiencePreviewVO liveAudience = audienceResolver.resolvePreview(payload);
        if (liveAudience.totalCount() <= 0) {
            throw BizException.validationError("所选校区与角色交集下暂无启用中的收件人，无法确认发布");
        }
        if (request.reviewedAudienceDigest() != null
                && !request.reviewedAudienceDigest().isBlank()
                && !request.reviewedAudienceDigest().trim().equals(liveAudience.audienceDigest())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    singleCampusOrNull(payload.campusIds()),
                    OP_CONFIRM_DRAFT,
                    draft.getTargetRef(),
                    null,
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(
                    ErrorCode.STALE_CONFIRMATION, "收件人名单已变化，请先刷新预览名单后再确认");
        }

        String reviewedDigest =
                audienceResolver.computeReviewedDigest(
                        draft.getActionType(),
                        draft.getTargetRef(),
                        request.expectedTargetVersion(),
                        payload,
                        liveAudience.audienceDigest());
        ReviewedNoticeSnapshotVO snapshot = new ReviewedNoticeSnapshotVO(payload, liveAudience);

        return persistConfirmation(
                actor,
                draft,
                request,
                List.of(),
                reviewedDigest,
                liveAudience.audienceDigest(),
                writeJson(snapshot),
                normalizedKey,
                requestDigest);
    }

    private ConfirmationCreationResult confirmRiskDraft(
            AuthenticatedActor actor,
            ActionDraftDO draft,
            DraftRevisionDO revision,
            ConfirmActionDraftRequest request,
            String normalizedKey,
            String requestDigest,
            String traceId) {
        RiskIncidentTargetSnapshot incident =
                requireVisibleIncident(actor, draft.getTargetRef(), traceId);
        if ("CLOSED".equals(incident.phase())) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "事件已结案，无法确认定级或调级草案");
        }
        if (!request.revisionNo().equals(draft.getCurrentRevisionNo())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.campusId(),
                    OP_CONFIRM_DRAFT,
                    draft.getTargetRef(),
                    null,
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(
                    ErrorCode.STALE_CONFIRMATION,
                    "只能确认最新修订版本（当前版本 " + draft.getCurrentRevisionNo() + "）");
        }
        requireCriticalCitationsValid(
                actor,
                draft.getId(),
                request.revisionNo(),
                incident.campusId(),
                draft.getTargetRef(),
                traceId);
        if (!request.expectedTargetVersion().equals(incident.version())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.campusId(),
                    OP_CONFIRM_DRAFT,
                    draft.getTargetRef(),
                    null,
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(
                    ErrorCode.VERSION_CONFLICT,
                    "事件版本已更新（当前版本 " + incident.version() + "），请刷新事件详情后再确认定级");
        }

        RiskDecisionDraftPayloadVO payload = readRiskPayload(revision.getPayload());
        String reviewedDigest =
                computeRiskReviewedDigest(
                        draft.getTargetRef(), request.expectedTargetVersion(), payload);
        ReviewedRiskSnapshotVO snapshot =
                new ReviewedRiskSnapshotVO(
                        payload,
                        incident.incidentId(),
                        incident.campusId(),
                        incident.phase(),
                        incident.currentRisk(),
                        incident.version());

        return persistConfirmation(
                actor,
                draft,
                request,
                List.of(),
                reviewedDigest,
                null,
                writeJson(snapshot),
                normalizedKey,
                requestDigest);
    }

    private ConfirmationCreationResult confirmTaskDispatchDraft(
            AuthenticatedActor actor,
            ActionDraftDO draft,
            DraftRevisionDO revision,
            ConfirmActionDraftRequest request,
            List<String> selectedItemIds,
            String normalizedKey,
            String requestDigest,
            String traceId) {
        RiskIncidentTargetSnapshot incident =
                requireVisibleIncident(actor, draft.getTargetRef(), traceId);
        if ("CLOSED".equals(incident.phase())) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "事件已结案，无法确认任务派发草案");
        }
        if (incident.currentRisk() == null || incident.currentRisk().isBlank()) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.campusId(),
                    OP_CONFIRM_DRAFT,
                    draft.getTargetRef(),
                    null,
                    "REJECTED",
                    ErrorCode.INCIDENT_NOT_GRADED);
            throw BizException.conflict(
                    ErrorCode.INCIDENT_NOT_GRADED, "事件尚未完成人工风险定级，不可确认或派发正式任务");
        }
        if (!request.revisionNo().equals(draft.getCurrentRevisionNo())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.campusId(),
                    OP_CONFIRM_DRAFT,
                    draft.getTargetRef(),
                    null,
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(
                    ErrorCode.STALE_CONFIRMATION,
                    "只能确认最新修订版本（当前版本 " + draft.getCurrentRevisionNo() + "）");
        }
        requireCriticalCitationsValid(
                actor,
                draft.getId(),
                request.revisionNo(),
                incident.campusId(),
                draft.getTargetRef(),
                traceId);
        if (!request.expectedTargetVersion().equals(incident.version())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.campusId(),
                    OP_CONFIRM_DRAFT,
                    draft.getTargetRef(),
                    null,
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(
                    ErrorCode.VERSION_CONFLICT,
                    "事件版本已更新（当前版本 " + incident.version() + "），请刷新事件详情后再确认派发");
        }

        if (selectedItemIds.isEmpty()) {
            throw BizException.validationError("DISPATCH_TASKS 确认必须至少勾选一项 selectedItemIds");
        }

        TaskDispatchDraftPayloadVO payload = readTaskDispatchPayload(revision.getPayload());
        Map<String, TaskDraftItemVO> itemsById = new LinkedHashMap<>();
        for (TaskDraftItemVO item : payload.items()) {
            itemsById.put(item.itemId(), item);
        }

        List<ReviewedTaskDispatchItemVO> reviewedItems = new ArrayList<>();
        List<String> failedResponders = new ArrayList<>();
        for (String itemId : selectedItemIds) {
            TaskDraftItemVO item = itemsById.get(itemId);
            if (item == null) {
                throw BizException.validationError("selectedItemIds 包含当前修订中不存在的草案项: " + itemId);
            }
            Optional<AccountEligibilitySnapshot> assigneeOpt =
                    campusDirectoryService.findAccountEligibility(item.assigneeId());
            if (assigneeOpt.isEmpty()
                    || !assigneeOpt.get().active()
                    || !ActorRole.RESPONDER.name().equals(assigneeOpt.get().role())
                    || !incident.campusId().equals(assigneeOpt.get().homeCampusId())) {
                String label =
                        assigneeOpt.map(AccountEligibilitySnapshot::login).orElse(item.assigneeId().toString());
                failedResponders.add(item.itemId() + ": " + label + " 不属于事件管辖校区或无处置资格");
            } else {
                AccountEligibilitySnapshot acc = assigneeOpt.get();
                reviewedItems.add(
                        new ReviewedTaskDispatchItemVO(
                                item.itemId(),
                                item.mode(),
                                item.title(),
                                item.requirementDescription(),
                                Boolean.TRUE.equals(item.required()),
                                acc.accountId(),
                                acc.login(),
                                acc.displayName(),
                                item.acceptanceCriteria()));
            }
        }

        if (!failedResponders.isEmpty()) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.campusId(),
                    OP_CONFIRM_DRAFT,
                    draft.getTargetRef(),
                    null,
                    "REJECTED",
                    ErrorCode.RESPONDER_INELIGIBLE);
            throw BizException.conflict(
                    ErrorCode.RESPONDER_INELIGIBLE,
                    "所选派发清单中存在无资格负责人（" + String.join("；", failedResponders) + "），请调整人选或取消勾选后再确认");
        }

        ReviewedTaskDispatchSnapshotVO snapshot =
                new ReviewedTaskDispatchSnapshotVO(
                        incident.incidentId(),
                        incident.campusId(),
                        incident.phase(),
                        incident.currentRisk(),
                        incident.version(),
                        payload.note(),
                        List.copyOf(reviewedItems));
        String reviewedDigest =
                computeTaskDispatchReviewedDigest(
                        incident.incidentId(), request.expectedTargetVersion(), snapshot);

        return persistConfirmation(
                actor,
                draft,
                request,
                selectedItemIds,
                reviewedDigest,
                null,
                writeJson(snapshot),
                normalizedKey,
                requestDigest);
    }

    private ConfirmationCreationResult persistConfirmation(
            AuthenticatedActor actor,
            ActionDraftDO draft,
            ConfirmActionDraftRequest request,
            List<String> selectedItemIds,
            String reviewedDigest,
            String audienceDigest,
            String snapshotJson,
            String normalizedKey,
            String requestDigest) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        UUID confirmationId = UUID.randomUUID();

        ActionConfirmationDO confirmation = new ActionConfirmationDO();
        confirmation.setId(confirmationId);
        confirmation.setActorId(actor.accountId());
        confirmation.setActionType(draft.getActionType());
        confirmation.setTargetRef(draft.getTargetRef());
        confirmation.setExpectedTargetVersion(request.expectedTargetVersion());
        confirmation.setDraftId(draft.getId());
        confirmation.setRevisionNo(request.revisionNo());
        confirmation.setSelectedItemIds(writeJson(selectedItemIds));
        confirmation.setReviewedDigest(reviewedDigest);
        confirmation.setAudienceDigest(audienceDigest);
        confirmation.setReviewedSnapshot(snapshotJson);
        confirmation.setConfirmedAt(now);
        actionConfirmationMapper.insertConfirmation(confirmation);

        actionDraftMapper.updateStatus(draft.getId(), STATUS_CONFIRMED, now);
        draft.setStatus(STATUS_CONFIRMED);

        if (normalizedKey != null) {
            commandReceiptService.recordReceipt(
                    actor.accountId(),
                    OP_CONFIRM_DRAFT,
                    normalizedKey,
                    requestDigest,
                    null,
                    confirmationId,
                    writeJson(Map.of("confirmationId", confirmationId, "draftId", draft.getId())),
                    now);
        }

        return new ConfirmationCreationResult(
                buildConfirmationResponse(actor, confirmation, draft), false);
    }

    public ActionConfirmationResponse getConfirmation(
            AuthenticatedActor actor, UUID confirmationId) {
        identityAuthorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        ActionConfirmationDO confirmation = actionConfirmationMapper.selectById(confirmationId);
        if (confirmation == null) {
            throw BizException.notFound("确认凭据不存在");
        }
        boolean isOwner = confirmation.getActorId().equals(actor.accountId());
        boolean hasScope;
        if (ACTION_SET_RISK_LEVEL.equals(confirmation.getActionType())) {
            ReviewedRiskSnapshotVO snapshot = readRiskSnapshot(confirmation.getReviewedSnapshot());
            hasScope = actor.hasCampusGrant(snapshot.incidentCampusId());
        } else if (ACTION_DISPATCH_TASKS.equals(confirmation.getActionType())) {
            ReviewedTaskDispatchSnapshotVO snapshot =
                    readTaskDispatchSnapshot(confirmation.getReviewedSnapshot());
            hasScope = actor.hasCampusGrant(snapshot.incidentCampusId());
        } else {
            ReviewedNoticeSnapshotVO snapshot =
                    readNoticeSnapshot(confirmation.getReviewedSnapshot());
            hasScope = hasAllCampusGrants(actor, snapshot.payload().campusIds());
        }
        if (!isOwner && !hasScope) {
            throw BizException.notFound("确认凭据不存在或不在当前管理校区范围内");
        }
        ActionDraftDO draft = actionDraftMapper.selectById(confirmation.getDraftId());
        return buildConfirmationResponse(actor, confirmation, draft);
    }

    /**
     * Locks an action confirmation row FOR UPDATE for atomic notice delivery execution.
     */
    public Optional<ConfirmationExecutionContext> lockConfirmationForExecution(UUID confirmationId) {
        ActionConfirmationDO confirmation =
                actionConfirmationMapper.selectByIdForUpdate(confirmationId);
        if (confirmation == null) {
            return Optional.empty();
        }
        ActionDraftDO draft = actionDraftMapper.selectById(confirmation.getDraftId());
        if (draft == null) {
            return Optional.empty();
        }
        if (!NoticeAudienceResolver.ACTION_PUBLISH_NOTICE.equals(confirmation.getActionType())) {
            return Optional.empty();
        }
        ReviewedNoticeSnapshotVO snapshot = readNoticeSnapshot(confirmation.getReviewedSnapshot());
        return Optional.of(
                new ConfirmationExecutionContext(
                        confirmation.getId(),
                        confirmation.getActorId(),
                        confirmation.getActionType(),
                        confirmation.getTargetRef(),
                        confirmation.getExpectedTargetVersion(),
                        confirmation.getDraftId(),
                        confirmation.getRevisionNo(),
                        draft.getCurrentRevisionNo(),
                        draft.getStatus(),
                        confirmation.getReviewedDigest(),
                        confirmation.getAudienceDigest(),
                        snapshot,
                        confirmation.getConfirmedAt()));
    }

    /**
     * Locks an action confirmation row FOR UPDATE for atomic risk decision execution.
     */
    public Optional<RiskConfirmationExecutionContext> lockRiskConfirmationForExecution(
            UUID confirmationId) {
        ActionConfirmationDO confirmation =
                actionConfirmationMapper.selectByIdForUpdate(confirmationId);
        if (confirmation == null) {
            return Optional.empty();
        }
        ActionDraftDO draft = actionDraftMapper.selectById(confirmation.getDraftId());
        if (draft == null) {
            return Optional.empty();
        }
        if (!ACTION_SET_RISK_LEVEL.equals(confirmation.getActionType())) {
            throw BizException.conflict(
                    ErrorCode.STALE_CONFIRMATION, "确认凭据动作类型不匹配（仅接受 SET_RISK_LEVEL 凭据）");
        }
        ReviewedRiskSnapshotVO snapshot = readRiskSnapshot(confirmation.getReviewedSnapshot());
        return Optional.of(
                new RiskConfirmationExecutionContext(
                        confirmation.getId(),
                        confirmation.getActorId(),
                        confirmation.getActionType(),
                        confirmation.getTargetRef(),
                        confirmation.getExpectedTargetVersion(),
                        confirmation.getDraftId(),
                        confirmation.getRevisionNo(),
                        draft.getCurrentRevisionNo(),
                        draft.getStatus(),
                        confirmation.getReviewedDigest(),
                        snapshot,
                        confirmation.getConfirmedAt()));
    }

    /**
     * Locks an action confirmation row FOR UPDATE for atomic task dispatch execution.
     */
    public Optional<TaskDispatchConfirmationExecutionContext>
            lockTaskDispatchConfirmationForExecution(UUID confirmationId) {
        ActionConfirmationDO confirmation =
                actionConfirmationMapper.selectByIdForUpdate(confirmationId);
        if (confirmation == null) {
            return Optional.empty();
        }
        ActionDraftDO draft = actionDraftMapper.selectById(confirmation.getDraftId());
        if (draft == null) {
            return Optional.empty();
        }
        if (!ACTION_DISPATCH_TASKS.equals(confirmation.getActionType())) {
            throw BizException.conflict(
                    ErrorCode.STALE_CONFIRMATION, "确认凭据动作类型不匹配（仅接受 DISPATCH_TASKS 凭据）");
        }
        ReviewedTaskDispatchSnapshotVO snapshot =
                readTaskDispatchSnapshot(confirmation.getReviewedSnapshot());
        List<String> selectedItemIds = readStringList(confirmation.getSelectedItemIds());
        return Optional.of(
                new TaskDispatchConfirmationExecutionContext(
                        confirmation.getId(),
                        confirmation.getActorId(),
                        confirmation.getActionType(),
                        confirmation.getTargetRef(),
                        confirmation.getExpectedTargetVersion(),
                        confirmation.getDraftId(),
                        confirmation.getRevisionNo(),
                        draft.getCurrentRevisionNo(),
                        draft.getStatus(),
                        confirmation.getReviewedDigest(),
                        selectedItemIds,
                        snapshot,
                        confirmation.getConfirmedAt()));
    }

    public boolean hasInvalidCriticalCitations(UUID draftId, int revisionNo) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        return evaluateCitations(draftId, revisionNo, now).stream()
                .anyMatch(c -> c.isCritical() && !c.validNow());
    }

    /**
     * Returns historical citations recorded on the draft revision bound to a confirmation, allowing
     * executed tasks or notices to trace the exact clause version used at execution time.
     */
    public List<DraftCitationVO> listCitationsForConfirmation(UUID confirmationId) {
        if (confirmationId == null) {
            return List.of();
        }
        ActionConfirmationDO confirmation = actionConfirmationMapper.selectById(confirmationId);
        if (confirmation == null) {
            return List.of();
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        return evaluateCitations(confirmation.getDraftId(), confirmation.getRevisionNo(), now);
    }

    public void markDraftExecuted(UUID draftId, Instant executedAt) {
        actionDraftMapper.updateStatus(draftId, STATUS_EXECUTED, executedAt);
    }

    private ActionDraftResponse buildDraftResponse(
            AuthenticatedActor actor, ActionDraftDO draft, List<DraftRevisionDO> revisions) {
        String actionType = draft.getActionType();
        List<DraftRevisionVO> revisionVos =
                revisions.stream()
                        .map(
                                r ->
                                        new DraftRevisionVO(
                                                r.getRevisionNo(),
                                                r.getEditorId(),
                                                r.getEditReason(),
                                                formatUtc(r.getCreatedAt()),
                                                deserializePayload(actionType, r.getPayload())))
                        .toList();
        Object currentPayload = revisionVos.get(revisionVos.size() - 1).payload();
        AudiencePreviewVO preview =
                NoticeAudienceResolver.ACTION_PUBLISH_NOTICE.equals(actionType)
                        ? audienceResolver.resolvePreview((NoticeDraftPayloadVO) currentPayload)
                        : null;

        List<CampusResponderVO> eligibleResponders = null;
        if (ACTION_DISPATCH_TASKS.equals(actionType)) {
            RiskTargetLookupPort lookup = riskTargetLookupProvider.getIfAvailable();
            if (lookup != null) {
                eligibleResponders =
                        lookup.findIncidentTarget(draft.getTargetRef())
                                .map(
                                        inc ->
                                                campusDirectoryService
                                                        .findEligibleRespondersForCampus(
                                                                inc.campusId()))
                                .orElse(List.of());
            } else {
                eligibleResponders = List.of();
            }
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        List<DraftCitationVO> citations =
                evaluateCitations(draft.getId(), draft.getCurrentRevisionNo(), now);
        boolean hasInvalidCritical =
                citations.stream().anyMatch(c -> c.isCritical() && !c.validNow());

        ActionConfirmationDO latestConf =
                actionConfirmationMapper.selectLatestByDraftId(draft.getId());
        ActionConfirmationResponse latestConfResp =
                latestConf == null ? null : buildConfirmationResponse(actor, latestConf, draft);

        return new ActionDraftResponse(
                draft.getId(),
                draft.getOrigin(),
                draft.getActionType(),
                draft.getTargetRef(),
                draft.getStatus(),
                draft.getCurrentRevisionNo(),
                draft.getAuthorId(),
                formatUtc(draft.getCreatedAt()),
                formatUtc(draft.getUpdatedAt()),
                currentPayload,
                revisionVos,
                preview,
                latestConfResp,
                draft.getSourceRunId(),
                draft.getDismissedBy(),
                draft.getDismissedAt() == null ? null : formatUtc(draft.getDismissedAt()),
                draft.getDismissReason(),
                citations,
                hasInvalidCritical,
                eligibleResponders);
    }

    private ActionConfirmationResponse buildConfirmationResponse(
            AuthenticatedActor actor, ActionConfirmationDO confirmation, ActionDraftDO draft) {
        String actionType = confirmation.getActionType();
        Object snapshotObj;
        if (ACTION_SET_RISK_LEVEL.equals(actionType)) {
            snapshotObj = readRiskSnapshot(confirmation.getReviewedSnapshot());
        } else if (ACTION_DISPATCH_TASKS.equals(actionType)) {
            snapshotObj = readTaskDispatchSnapshot(confirmation.getReviewedSnapshot());
        } else {
            snapshotObj = readNoticeSnapshot(confirmation.getReviewedSnapshot());
        }
        List<String> selectedItemIds = readStringList(confirmation.getSelectedItemIds());

        Optional<CommandReceiptRecord> receiptOpt =
                commandReceiptService.findByConfirmationId(confirmation.getId());
        if (receiptOpt.isPresent()) {
            CommandReceiptRecord receipt = receiptOpt.get();
            CommandReceiptSummaryVO receiptVo =
                    new CommandReceiptSummaryVO(
                            receipt.receiptId(),
                            receipt.operation(),
                            receipt.idempotencyKey(),
                            receipt.confirmationId(),
                            receipt.resultRef(),
                            formatUtc(receipt.executedAt()),
                            readMap(receipt.responseSummaryJson()));
            return new ActionConfirmationResponse(
                    confirmation.getId(),
                    confirmation.getActorId(),
                    confirmation.getActionType(),
                    confirmation.getTargetRef(),
                    confirmation.getExpectedTargetVersion(),
                    confirmation.getDraftId(),
                    confirmation.getRevisionNo(),
                    confirmation.getReviewedDigest(),
                    confirmation.getAudienceDigest(),
                    formatUtc(confirmation.getConfirmedAt()),
                    CONF_EXECUTED,
                    List.of(),
                    snapshotObj,
                    receiptVo,
                    selectedItemIds);
        }

        List<String> staleReasons = new ArrayList<>();
        if (draft != null) {
            if (!confirmation.getRevisionNo().equals(draft.getCurrentRevisionNo())) {
                staleReasons.add("DRAFT_SUPERSEDED");
            }
            if (STATUS_EXECUTED.equals(draft.getStatus())) {
                staleReasons.add(
                        NoticeAudienceResolver.ACTION_PUBLISH_NOTICE.equals(actionType)
                                ? "TARGET_ALREADY_EXISTS"
                                : "TARGET_ALREADY_EXECUTED");
            }
            if (STATUS_DISMISSED.equals(draft.getStatus())) {
                staleReasons.add("DRAFT_DISMISSED");
            }
        }

        if (hasInvalidCriticalCitations(confirmation.getDraftId(), confirmation.getRevisionNo())) {
            staleReasons.add("CRITICAL_CLAUSE_INVALIDATED");
        }

        if (ACTION_SET_RISK_LEVEL.equals(actionType)) {
            ReviewedRiskSnapshotVO riskSnap = (ReviewedRiskSnapshotVO) snapshotObj;
            if (!actor.hasCampusGrant(riskSnap.incidentCampusId())) {
                staleReasons.add("CAMPUS_GRANT_REVOKED");
            }
            RiskTargetLookupPort lookup = riskTargetLookupProvider.getIfAvailable();
            Optional<RiskIncidentTargetSnapshot> liveOpt =
                    lookup == null
                            ? Optional.empty()
                            : lookup.findIncidentTarget(confirmation.getTargetRef());
            if (liveOpt.isEmpty() || "CLOSED".equals(liveOpt.get().phase())) {
                staleReasons.add("INCIDENT_CLOSED");
            } else if (liveOpt.get().version() != confirmation.getExpectedTargetVersion()) {
                staleReasons.add("TARGET_VERSION_CHANGED");
            }
        } else if (ACTION_DISPATCH_TASKS.equals(actionType)) {
            ReviewedTaskDispatchSnapshotVO dispatchSnap =
                    (ReviewedTaskDispatchSnapshotVO) snapshotObj;
            if (!actor.hasCampusGrant(dispatchSnap.incidentCampusId())) {
                staleReasons.add("CAMPUS_GRANT_REVOKED");
            }
            RiskTargetLookupPort lookup = riskTargetLookupProvider.getIfAvailable();
            Optional<RiskIncidentTargetSnapshot> liveOpt =
                    lookup == null
                            ? Optional.empty()
                            : lookup.findIncidentTarget(confirmation.getTargetRef());
            if (liveOpt.isEmpty() || "CLOSED".equals(liveOpt.get().phase())) {
                staleReasons.add("INCIDENT_CLOSED");
            } else {
                if (liveOpt.get().currentRisk() == null || liveOpt.get().currentRisk().isBlank()) {
                    staleReasons.add("INCIDENT_NOT_GRADED");
                }
                if (liveOpt.get().version() != confirmation.getExpectedTargetVersion()) {
                    staleReasons.add("TARGET_VERSION_CHANGED");
                }
            }
            boolean responderInvalid =
                    dispatchSnap.selectedItems().stream()
                            .anyMatch(
                                    item -> {
                                        Optional<AccountEligibilitySnapshot> accOpt =
                                                campusDirectoryService.findAccountEligibility(
                                                        item.assigneeId());
                                        return accOpt.isEmpty()
                                                || !accOpt.get().active()
                                                || !ActorRole.RESPONDER
                                                        .name()
                                                        .equals(accOpt.get().role())
                                                || !dispatchSnap
                                                        .incidentCampusId()
                                                        .equals(accOpt.get().homeCampusId());
                                    });
            if (responderInvalid) {
                staleReasons.add("RESPONDER_INELIGIBLE");
            }
        } else {
            ReviewedNoticeSnapshotVO noticeSnap = (ReviewedNoticeSnapshotVO) snapshotObj;
            if (!hasAllCampusGrants(actor, noticeSnap.payload().campusIds())) {
                staleReasons.add("CAMPUS_GRANT_REVOKED");
            }
            AudiencePreviewVO liveAudience = audienceResolver.resolvePreview(noticeSnap.payload());
            if (!liveAudience.audienceDigest().equals(confirmation.getAudienceDigest())) {
                staleReasons.add("AUDIENCE_CHANGED");
            }
        }

        String status = staleReasons.isEmpty() ? CONF_PENDING : CONF_STALE;
        return new ActionConfirmationResponse(
                confirmation.getId(),
                confirmation.getActorId(),
                confirmation.getActionType(),
                confirmation.getTargetRef(),
                confirmation.getExpectedTargetVersion(),
                confirmation.getDraftId(),
                confirmation.getRevisionNo(),
                confirmation.getReviewedDigest(),
                confirmation.getAudienceDigest(),
                formatUtc(confirmation.getConfirmedAt()),
                status,
                List.copyOf(staleReasons),
                snapshotObj,
                null,
                selectedItemIds);
    }

    private void requireCriticalCitationsValid(
            AuthenticatedActor actor,
            UUID draftId,
            int revisionNo,
            UUID campusId,
            UUID targetRef,
            String traceId) {
        if (hasInvalidCriticalCitations(draftId, revisionNo)) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    campusId,
                    OP_CONFIRM_DRAFT,
                    targetRef,
                    null,
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(
                    ErrorCode.STALE_CONFIRMATION,
                    "草案依赖的关键条款已失效或发生实质变更，请重新检索现行预案、修订草案并重新确认");
        }
    }

    private List<DraftCitationVO> evaluateCitations(UUID draftId, int revisionNo, Instant now) {
        List<DraftCitationDO> rows =
                draftCitationMapper.selectByDraftAndRevision(draftId, revisionNo);
        if (rows.isEmpty()) {
            return List.of();
        }
        ClauseValidityLookupPort lookup = clauseValidityLookupProvider.getIfAvailable();
        List<DraftCitationVO> results = new ArrayList<>(rows.size());
        for (DraftCitationDO row : rows) {
            boolean critical = Boolean.TRUE.equals(row.getIsCritical());
            long recordedRev = row.getMaterialRevision() == null ? 1L : row.getMaterialRevision();
            Long currentRev = null;
            boolean validNow;
            String invalidReason;
            if (lookup == null) {
                validNow = true;
                invalidReason = null;
                currentRev = recordedRev;
            } else {
                Optional<ClauseValiditySnapshot> liveOpt =
                        lookup.findClauseVersion(row.getClauseVersionId());
                if (liveOpt.isEmpty()) {
                    validNow = false;
                    invalidReason = "CLAUSE_NOT_FOUND";
                } else {
                    ClauseValiditySnapshot live = liveOpt.get();
                    currentRev = live.currentMaterialRevision();
                    invalidReason = live.resolveInvalidReason(recordedRev, now);
                    validNow = invalidReason == null;
                }
            }
            results.add(
                    new DraftCitationVO(
                            row.getId(),
                            row.getClauseVersionId(),
                            row.getClauseId(),
                            recordedRev,
                            currentRev,
                            critical,
                            validNow,
                            invalidReason,
                            row.getSupportedStatement(),
                            row.getLocator(),
                            row.getEdition(),
                            row.getSourceTitle()));
        }
        return List.copyOf(results);
    }

    private void persistDraftCitations(
            UUID draftId, int revisionNo, List<DraftCitationInputVO> inputs, Instant now) {
        if (inputs.isEmpty()) {
            return;
        }
        ClauseValidityLookupPort lookup = clauseValidityLookupProvider.getIfAvailable();
        if (lookup == null) {
            throw BizException.validationError("知识条款校验服务不可用，无法保存草案条款引用");
        }
        Set<UUID> seenClauseVersionIds = new LinkedHashSet<>();
        for (DraftCitationInputVO input : inputs) {
            if (!seenClauseVersionIds.add(input.clauseVersionId())) {
                continue;
            }
            ClauseValiditySnapshot live =
                    lookup.findClauseVersion(input.clauseVersionId())
                            .orElseThrow(
                                    () ->
                                            BizException.validationError(
                                                    "引用的条款版本不存在: " + input.clauseVersionId()));
            if (!live.isActiveAt(now)) {
                throw BizException.validationError(
                        "仅可引用现行有效且索引就绪的条款版本: " + live.locator());
            }
            DraftCitationDO citationDO = new DraftCitationDO();
            citationDO.setId(UUID.randomUUID());
            citationDO.setDraftId(draftId);
            citationDO.setRevisionNo(revisionNo);
            citationDO.setClauseVersionId(live.clauseVersionId());
            citationDO.setClauseId(live.clauseId());
            citationDO.setMaterialRevision(live.currentMaterialRevision());
            citationDO.setIsCritical(input.isCritical() == null || input.isCritical());
            citationDO.setSupportedStatement(input.supportedStatement());
            citationDO.setLocator(live.locator());
            citationDO.setEdition(live.edition());
            citationDO.setSourceTitle(live.sourceTitle());
            citationDO.setCreatedAt(now);
            draftCitationMapper.insertCitation(citationDO);
        }
    }

    private void copyCitationsToRevision(
            UUID draftId, int fromRevisionNo, int toRevisionNo, Instant now) {
        List<DraftCitationDO> previous =
                draftCitationMapper.selectByDraftAndRevision(draftId, fromRevisionNo);
        for (DraftCitationDO old : previous) {
            DraftCitationDO copy = new DraftCitationDO();
            copy.setId(UUID.randomUUID());
            copy.setDraftId(draftId);
            copy.setRevisionNo(toRevisionNo);
            copy.setClauseVersionId(old.getClauseVersionId());
            copy.setClauseId(old.getClauseId());
            copy.setMaterialRevision(old.getMaterialRevision());
            copy.setIsCritical(old.getIsCritical());
            copy.setSupportedStatement(old.getSupportedStatement());
            copy.setLocator(old.getLocator());
            copy.setEdition(old.getEdition());
            copy.setSourceTitle(old.getSourceTitle());
            copy.setCreatedAt(now);
            draftCitationMapper.insertCitation(copy);
        }
    }

    private Optional<List<UUID>> resolveDraftCampuses(
            ActionDraftDO draft, DraftRevisionDO latestRev) {
        if (isIncidentScopedAction(draft.getActionType())) {
            RiskTargetLookupPort lookup = riskTargetLookupProvider.getIfAvailable();
            if (lookup == null) {
                return Optional.empty();
            }
            return lookup.findIncidentTarget(draft.getTargetRef())
                    .map(inc -> List.of(inc.campusId()));
        }
        NoticeDraftPayloadVO payload = readNoticePayload(latestRev.getPayload());
        return Optional.of(payload.campusIds());
    }

    private String summarizeDraftTitle(String actionType, String payloadJson) {
        if (ACTION_SET_RISK_LEVEL.equals(actionType)) {
            RiskDecisionDraftPayloadVO p = readRiskPayload(payloadJson);
            return "风险定级草案（" + p.newRisk() + "）";
        }
        if (ACTION_DISPATCH_TASKS.equals(actionType)) {
            TaskDispatchDraftPayloadVO p = readTaskDispatchPayload(payloadJson);
            return "任务派发草案（" + p.items().size() + " 项）";
        }
        NoticeDraftPayloadVO p = readNoticePayload(payloadJson);
        return p.title();
    }

    private Object deserializePayload(String actionType, String payloadJson) {
        if (ACTION_SET_RISK_LEVEL.equals(actionType)) {
            return readRiskPayload(payloadJson);
        }
        if (ACTION_DISPATCH_TASKS.equals(actionType)) {
            return readTaskDispatchPayload(payloadJson);
        }
        return readNoticePayload(payloadJson);
    }

    private RiskIncidentTargetSnapshot requireVisibleIncident(
            AuthenticatedActor actor, UUID incidentId, String traceId) {
        RiskTargetLookupPort lookup = riskTargetLookupProvider.getIfAvailable();
        Optional<RiskIncidentTargetSnapshot> incidentOpt =
                lookup == null ? Optional.empty() : lookup.findIncidentTarget(incidentId);
        if (incidentOpt.isEmpty() || !actor.hasCampusGrant(incidentOpt.get().campusId())) {
            if (traceId != null) {
                auditTrailService.recordAttempt(
                        traceId,
                        actor.accountId(),
                        incidentOpt.map(RiskIncidentTargetSnapshot::campusId).orElse(null),
                        "ACCESS_INCIDENT_DRAFT_TARGET",
                        incidentId,
                        null,
                        "REJECTED",
                        ErrorCode.NOT_FOUND);
            }
            throw BizException.notFound("事件不存在或不在当前管理校区范围内");
        }
        return incidentOpt.get();
    }

    private RiskDecisionDraftPayloadVO normalizeAndValidateRiskPayload(JsonNode payloadNode) {
        if (payloadNode == null || payloadNode.isNull() || !payloadNode.isObject()) {
            throw BizException.validationError("SET_RISK_LEVEL 的 payload 必须为 JSON 对象");
        }
        RiskDecisionDraftPayloadVO raw;
        try {
            raw = objectMapper.treeToValue(payloadNode, RiskDecisionDraftPayloadVO.class);
        } catch (Exception ex) {
            throw BizException.validationError("SET_RISK_LEVEL 的 payload 格式无效");
        }
        String newRisk =
                raw.newRisk() == null ? "" : raw.newRisk().trim().toUpperCase(Locale.ROOT);
        if (!VALID_RISK_LEVELS.contains(newRisk)) {
            throw BizException.validationError("newRisk 必须为 LOW、MEDIUM 或 HIGH");
        }
        String facts = raw.facts() == null ? "" : raw.facts().trim();
        if (facts.isEmpty() || facts.length() > 2000) {
            throw BizException.validationError("现场核实事实 facts 长度必须为 1–2000 字符");
        }
        String reason = raw.reason() == null ? "" : raw.reason().trim();
        if (reason.isEmpty() || reason.length() > 1000) {
            throw BizException.validationError("定级或调级理由 reason 长度必须为 1–1000 字符");
        }
        List<RiskBasisRefVO> normalizedBasis = new ArrayList<>();
        if (raw.basisRefs() != null) {
            if (raw.basisRefs().size() > 20) {
                throw BizException.validationError("条款依据 basisRefs 最多包含 20 项");
            }
            for (RiskBasisRefVO item : raw.basisRefs()) {
                if (item == null) {
                    continue;
                }
                String note = trimToNull(item.note());
                if (note != null && note.length() > 300) {
                    throw BizException.validationError("依据说明 note 长度不能超过 300 字符");
                }
                normalizedBasis.add(
                        new RiskBasisRefVO(
                                item.clauseVersionId(),
                                trimToNull(item.clauseKey()),
                                trimToNull(item.locator()),
                                trimToNull(item.edition()),
                                trimToNull(item.sourceTitle()),
                                note));
            }
        }
        return new RiskDecisionDraftPayloadVO(
                newRisk, facts, List.copyOf(normalizedBasis), reason);
    }

    private TaskDispatchDraftPayloadVO normalizeAndValidateTaskDispatchPayload(
            JsonNode payloadNode) {
        if (payloadNode == null || payloadNode.isNull() || !payloadNode.isObject()) {
            throw BizException.validationError("DISPATCH_TASKS 的 payload 必须为 JSON 对象");
        }
        TaskDispatchDraftPayloadVO raw;
        try {
            raw = objectMapper.treeToValue(payloadNode, TaskDispatchDraftPayloadVO.class);
        } catch (Exception ex) {
            throw BizException.validationError("DISPATCH_TASKS 的 payload 格式无效");
        }
        String note = trimToNull(raw.note());
        if (note != null && note.length() > 1000) {
            throw BizException.validationError("派发说明 note 长度不能超过 1000 字符");
        }
        if (raw.items() == null || raw.items().isEmpty()) {
            throw BizException.validationError("DISPATCH_TASKS 草案必须包含至少 1 项任务清单");
        }
        if (raw.items().size() > 20) {
            throw BizException.validationError("单份派发草案最多包含 20 项任务");
        }

        Set<String> seenItemIds = new LinkedHashSet<>();
        List<TaskDraftItemVO> normalizedItems = new ArrayList<>(raw.items().size());
        for (TaskDraftItemVO item : raw.items()) {
            if (item == null) {
                throw BizException.validationError("任务清单中不能包含空项");
            }
            String itemId = item.itemId() == null ? "" : item.itemId().trim();
            if (itemId.isEmpty() || itemId.length() > 64) {
                throw BizException.validationError("每项任务必须提供 1–64 字符的稳定 itemId");
            }
            if (!seenItemIds.add(itemId)) {
                throw BizException.validationError("任务清单中 itemId 不能重复: " + itemId);
            }
            String mode =
                    item.mode() == null || item.mode().isBlank()
                            ? "NEW"
                            : item.mode().trim().toUpperCase(Locale.ROOT);
            if (!VALID_TASK_MODES.contains(mode)) {
                throw BizException.validationError("S06 任务派发 mode 仅支持 NEW");
            }
            String title = item.title() == null ? "" : item.title().trim();
            if (title.isEmpty() || title.length() > 200) {
                throw BizException.validationError("任务标题 title 长度必须为 1–200 字符");
            }
            String reqDesc =
                    item.requirementDescription() == null
                            ? ""
                            : item.requirementDescription().trim();
            if (reqDesc.isEmpty() || reqDesc.length() > 500) {
                throw BizException.validationError(
                        "事项说明 requirementDescription 长度必须为 1–500 字符");
            }
            if (item.assigneeId() == null) {
                throw BizException.validationError("每项任务必须指定负责人 assigneeId");
            }
            String criteria =
                    item.acceptanceCriteria() == null ? "" : item.acceptanceCriteria().trim();
            if (criteria.isEmpty() || criteria.length() > 1000) {
                throw BizException.validationError(
                        "验收要求 acceptanceCriteria 长度必须为 1–1000 字符");
            }
            normalizedItems.add(
                    new TaskDraftItemVO(
                            itemId,
                            mode,
                            title,
                            reqDesc,
                            item.required() == null || item.required(),
                            item.assigneeId(),
                            criteria));
        }

        return new TaskDispatchDraftPayloadVO(note, List.copyOf(normalizedItems));
    }

    private List<DraftCitationInputVO> normalizeCitationInputs(List<DraftCitationInputVO> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        if (raw.size() > 20) {
            throw BizException.validationError("单次修订最多附带 20 条条款引用");
        }
        List<DraftCitationInputVO> normalized = new ArrayList<>(raw.size());
        for (DraftCitationInputVO item : raw) {
            if (item == null || item.clauseVersionId() == null) {
                throw BizException.validationError("条款引用必须提供 clauseVersionId");
            }
            String stmt =
                    item.supportedStatement() == null ? "" : item.supportedStatement().trim();
            if (stmt.isEmpty() || stmt.length() > 500) {
                throw BizException.validationError(
                        "条款引用 supportedStatement 长度必须为 1–500 字符");
            }
            normalized.add(
                    new DraftCitationInputVO(
                            item.clauseVersionId(),
                            item.isCritical() == null || item.isCritical(),
                            stmt));
        }
        return List.copyOf(normalized);
    }

    private List<String> normalizeSelectedItemIds(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        Set<String> deduplicated = new LinkedHashSet<>();
        for (String id : raw) {
            if (id != null && !id.isBlank()) {
                deduplicated.add(id.trim());
            }
        }
        return List.copyOf(deduplicated);
    }

    private NoticeDraftPayloadVO convertNoticePayload(JsonNode payloadNode) {
        if (payloadNode == null || payloadNode.isNull() || !payloadNode.isObject()) {
            throw BizException.validationError("PUBLISH_NOTICE 的 payload 必须为 JSON 对象");
        }
        try {
            return objectMapper.treeToValue(payloadNode, NoticeDraftPayloadVO.class);
        } catch (Exception ex) {
            throw BizException.validationError("PUBLISH_NOTICE 的 payload 格式无效");
        }
    }

    private String computeRiskReviewedDigest(
            UUID incidentId, long expectedTargetVersion, RiskDecisionDraftPayloadVO payload) {
        String canonical =
                "REVIEW_RISK:v1|"
                        + ACTION_SET_RISK_LEVEL
                        + "|"
                        + incidentId
                        + "|"
                        + expectedTargetVersion
                        + "|"
                        + writeJson(payload);
        return TokenDigester.sha256Hex(canonical);
    }

    private String computeTaskDispatchReviewedDigest(
            UUID incidentId, long expectedTargetVersion, ReviewedTaskDispatchSnapshotVO snapshot) {
        String canonical =
                "REVIEW_DISPATCH:v1|"
                        + ACTION_DISPATCH_TASKS
                        + "|"
                        + incidentId
                        + "|"
                        + expectedTargetVersion
                        + "|"
                        + writeJson(snapshot);
        return TokenDigester.sha256Hex(canonical);
    }

    private void requireAuthorizedCampusesWithAttempt(
            AuthenticatedActor actor,
            List<UUID> campusIds,
            String action,
            UUID targetRef,
            UUID confirmationId,
            String traceId) {
        Set<UUID> requested = new LinkedHashSet<>(campusIds);
        try {
            identityAuthorizationService.requireAllAdminCampusGrants(actor, requested);
        } catch (BizException ex) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    singleCampusOrNull(campusIds),
                    action,
                    targetRef,
                    confirmationId,
                    "REJECTED",
                    ex.getCode());
            throw ex;
        }
    }

    private static boolean isIncidentScopedAction(String actionType) {
        return ACTION_SET_RISK_LEVEL.equals(actionType)
                || ACTION_DISPATCH_TASKS.equals(actionType);
    }

    private static boolean hasAllCampusGrants(AuthenticatedActor actor, List<UUID> campusIds) {
        if (!actor.isDutyAdmin() || campusIds == null || campusIds.isEmpty()) {
            return false;
        }
        return campusIds.stream().allMatch(actor::hasCampusGrant);
    }

    private static String normalizeActionType(String raw) {
        String normalized = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!NoticeAudienceResolver.ACTION_PUBLISH_NOTICE.equals(normalized)
                && !ACTION_SET_RISK_LEVEL.equals(normalized)
                && !ACTION_DISPATCH_TASKS.equals(normalized)) {
            throw BizException.validationError(
                    "当前仅支持 actionType = PUBLISH_NOTICE、SET_RISK_LEVEL 或 DISPATCH_TASKS");
        }
        return normalized;
    }

    private static String normalizeOptionalStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if (!VALID_DRAFT_STATUSES.contains(normalized)) {
            throw BizException.validationError("无效的草案状态 status: " + raw);
        }
        return normalized;
    }

    private static String normalizeOptionalOrigin(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if (!VALID_ORIGINS.contains(normalized)) {
            throw BizException.validationError("无效的草案来源 origin: " + raw);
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

    private static String normalizeOptionalReason(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() > 500) {
            throw BizException.validationError("编辑原因长度不能超过 500 字符");
        }
        return trimmed;
    }

    private static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String computeDraftRequestDigest(
            String actionType,
            UUID targetRef,
            Object payload,
            String editReason,
            List<DraftCitationInputVO> citations) {
        String canonical =
                "DRAFT:v2|"
                        + actionType
                        + "|"
                        + (targetRef == null ? "" : targetRef)
                        + "|"
                        + writeJson(payload)
                        + "|"
                        + (editReason == null ? "" : editReason)
                        + "|"
                        + writeJson(citations);
        return TokenDigester.sha256Hex(canonical);
    }

    private static UUID singleCampusOrNull(List<UUID> campusIds) {
        return campusIds != null && campusIds.size() == 1 ? campusIds.get(0) : null;
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize JSON payload", ex);
        }
    }

    private NoticeDraftPayloadVO readNoticePayload(String json) {
        try {
            return objectMapper.readValue(json, NoticeDraftPayloadVO.class);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to deserialize notice draft payload", ex);
        }
    }

    private RiskDecisionDraftPayloadVO readRiskPayload(String json) {
        try {
            return objectMapper.readValue(json, RiskDecisionDraftPayloadVO.class);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to deserialize risk draft payload", ex);
        }
    }

    private TaskDispatchDraftPayloadVO readTaskDispatchPayload(String json) {
        try {
            return objectMapper.readValue(json, TaskDispatchDraftPayloadVO.class);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to deserialize task dispatch payload", ex);
        }
    }

    private ReviewedNoticeSnapshotVO readNoticeSnapshot(String json) {
        try {
            return objectMapper.readValue(json, ReviewedNoticeSnapshotVO.class);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to deserialize notice snapshot", ex);
        }
    }

    private ReviewedRiskSnapshotVO readRiskSnapshot(String json) {
        try {
            return objectMapper.readValue(json, ReviewedRiskSnapshotVO.class);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to deserialize risk snapshot", ex);
        }
    }

    private ReviewedTaskDispatchSnapshotVO readTaskDispatchSnapshot(String json) {
        try {
            return objectMapper.readValue(json, ReviewedTaskDispatchSnapshotVO.class);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to deserialize task dispatch snapshot", ex);
        }
    }

    private List<String> readStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private Map<String, Object> readMap(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception ex) {
            return Map.of();
        }
    }

    private static String formatUtc(Instant instant) {
        return DateTimeFormatter.ISO_INSTANT.format(instant);
    }
}
