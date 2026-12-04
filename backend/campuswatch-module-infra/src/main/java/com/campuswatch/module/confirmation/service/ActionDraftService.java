package com.campuswatch.module.confirmation.service;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.common.security.TokenDigester;
import com.campuswatch.module.confirmation.controller.vo.ActionConfirmationResponse;
import com.campuswatch.module.confirmation.controller.vo.ActionDraftResponse;
import com.campuswatch.module.confirmation.controller.vo.AudiencePreviewVO;
import com.campuswatch.module.confirmation.controller.vo.CommandReceiptSummaryVO;
import com.campuswatch.module.confirmation.controller.vo.ConfirmActionDraftRequest;
import com.campuswatch.module.confirmation.controller.vo.CreateActionDraftRequest;
import com.campuswatch.module.confirmation.controller.vo.CreateDraftRevisionRequest;
import com.campuswatch.module.confirmation.controller.vo.DraftRevisionVO;
import com.campuswatch.module.confirmation.controller.vo.NoticeDraftPayloadVO;
import com.campuswatch.module.confirmation.controller.vo.ReviewedNoticeSnapshotVO;
import com.campuswatch.module.confirmation.controller.vo.ReviewedRiskSnapshotVO;
import com.campuswatch.module.confirmation.controller.vo.RiskBasisRefVO;
import com.campuswatch.module.confirmation.controller.vo.RiskDecisionDraftPayloadVO;
import com.campuswatch.module.confirmation.dal.ActionConfirmationMapper;
import com.campuswatch.module.confirmation.dal.ActionDraftMapper;
import com.campuswatch.module.confirmation.dal.DraftRevisionMapper;
import com.campuswatch.module.confirmation.dal.dataobject.ActionConfirmationDO;
import com.campuswatch.module.confirmation.dal.dataobject.ActionDraftDO;
import com.campuswatch.module.confirmation.dal.dataobject.DraftRevisionDO;
import com.campuswatch.module.identity.service.IdentityAuthorizationService;
import com.campuswatch.module.tracking.service.AuditTrailService;
import com.campuswatch.module.tracking.service.CommandReceiptRecord;
import com.campuswatch.module.tracking.service.CommandReceiptService;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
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
 * Manages manual action drafts, append-only revisions, human confirmations, and live confirmation
 * staleness checks across PUBLISH_NOTICE and SET_RISK_LEVEL actions. Never mutates formal target
 * domain tables directly.
 */
@Service
public class ActionDraftService {

    public static final String ORIGIN_MANUAL = "MANUAL";
    public static final String ACTION_SET_RISK_LEVEL = "SET_RISK_LEVEL";
    public static final String STATUS_DRAFT = "DRAFT";
    public static final String STATUS_CONFIRMED = "CONFIRMED";
    public static final String STATUS_EXECUTED = "EXECUTED";
    public static final String STATUS_DISMISSED = "DISMISSED";

    public static final String CONF_PENDING = "PENDING";
    public static final String CONF_EXECUTED = "EXECUTED";
    public static final String CONF_STALE = "STALE";

    public static final Set<String> VALID_RISK_LEVELS = Set.of("LOW", "MEDIUM", "HIGH");

    private static final String OP_CREATE_DRAFT = "CREATE_ACTION_DRAFT";
    private static final String OP_CONFIRM_DRAFT = "CONFIRM_ACTION_DRAFT";

    private final ActionDraftMapper actionDraftMapper;
    private final DraftRevisionMapper draftRevisionMapper;
    private final ActionConfirmationMapper actionConfirmationMapper;
    private final NoticeAudienceResolver audienceResolver;
    private final ObjectProvider<RiskTargetLookupPort> riskTargetLookupProvider;
    private final IdentityAuthorizationService identityAuthorizationService;
    private final CommandReceiptService commandReceiptService;
    private final AuditTrailService auditTrailService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public ActionDraftService(
            ActionDraftMapper actionDraftMapper,
            DraftRevisionMapper draftRevisionMapper,
            ActionConfirmationMapper actionConfirmationMapper,
            NoticeAudienceResolver audienceResolver,
            ObjectProvider<RiskTargetLookupPort> riskTargetLookupProvider,
            IdentityAuthorizationService identityAuthorizationService,
            CommandReceiptService commandReceiptService,
            AuditTrailService auditTrailService,
            ObjectMapper objectMapper,
            Clock clock) {
        this.actionDraftMapper = actionDraftMapper;
        this.draftRevisionMapper = draftRevisionMapper;
        this.actionConfirmationMapper = actionConfirmationMapper;
        this.audienceResolver = audienceResolver;
        this.riskTargetLookupProvider = riskTargetLookupProvider;
        this.identityAuthorizationService = identityAuthorizationService;
        this.commandReceiptService = commandReceiptService;
        this.auditTrailService = auditTrailService;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public record DraftCreationResult(ActionDraftResponse response, boolean replayed) {}

    public record ConfirmationCreationResult(
            ActionConfirmationResponse response, boolean replayed) {}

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
        return createNoticeDraft(actor, request, idempotencyKey, traceId);
    }

    private DraftCreationResult createNoticeDraft(
            AuthenticatedActor actor,
            CreateActionDraftRequest request,
            String idempotencyKey,
            String traceId) {
        NoticeDraftPayloadVO rawPayload = convertNoticePayload(request.payload());
        NoticeDraftPayloadVO normalized = audienceResolver.normalizeAndValidatePayload(rawPayload);
        audienceResolver.requireExistingCampuses(normalized.campusIds());
        requireAuthorizedCampusesWithAttempt(
                actor, normalized.campusIds(), OP_CREATE_DRAFT, null, null, traceId);

        String normalizedKey = normalizeOptionalKey(idempotencyKey);
        String editReason = normalizeOptionalReason(request.editReason());
        String requestDigest =
                computeDraftRequestDigest(
                        NoticeAudienceResolver.ACTION_PUBLISH_NOTICE, null, normalized, editReason);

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
        draft.setSourceRunId(null);
        draft.setOrigin(ORIGIN_MANUAL);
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
        String normalizedKey = normalizeOptionalKey(idempotencyKey);
        String editReason = normalizeOptionalReason(request.editReason());
        String requestDigest =
                computeDraftRequestDigest(ACTION_SET_RISK_LEVEL, incidentId, normalized, editReason);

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
        if (ACTION_SET_RISK_LEVEL.equals(draft.getActionType())) {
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

        if (ACTION_SET_RISK_LEVEL.equals(draft.getActionType())) {
            RiskIncidentTargetSnapshot incident =
                    requireVisibleIncident(actor, draft.getTargetRef(), traceId);
            if ("CLOSED".equals(incident.phase())) {
                throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "事件已结案，无法继续修订定级草案");
            }
        } else {
            NoticeDraftPayloadVO previousPayload =
                    readNoticePayload(existingRevisions.get(existingRevisions.size() - 1).getPayload());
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
            RiskDecisionDraftPayloadVO normalized = normalizeAndValidateRiskPayload(request.payload());
            serializedPayload = writeJson(normalized);
        } else {
            NoticeDraftPayloadVO normalized =
                    audienceResolver.normalizeAndValidatePayload(convertNoticePayload(request.payload()));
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

        int newRevisionNo = draft.getCurrentRevisionNo() + 1;
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        DraftRevisionDO revision = new DraftRevisionDO();
        revision.setDraftId(draftId);
        revision.setRevisionNo(newRevisionNo);
        revision.setPayload(serializedPayload);
        revision.setEditorId(actor.accountId());
        revision.setEditReason(normalizeOptionalReason(request.editReason()));
        revision.setCreatedAt(now);
        draftRevisionMapper.insertRevision(revision);

        int updated =
                actionDraftMapper.advanceRevision(
                        draftId, draft.getCurrentRevisionNo(), newRevisionNo, STATUS_DRAFT, now);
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
    public ConfirmationCreationResult confirmDraft(
            AuthenticatedActor actor,
            UUID draftId,
            ConfirmActionDraftRequest request,
            String idempotencyKey,
            String traceId) {
        identityAuthorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);

        String normalizedKey = normalizeOptionalKey(idempotencyKey);
        String requestDigest =
                TokenDigester.sha256Hex(
                        "CONFIRM:v1|"
                                + draftId
                                + "|"
                                + request.revisionNo()
                                + "|"
                                + request.expectedTargetVersion()
                                + "|"
                                + (request.reviewedAudienceDigest() == null
                                        ? ""
                                        : request.reviewedAudienceDigest().trim()));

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
        confirmation.setSelectedItemIds("[]");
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
        } else {
            ReviewedNoticeSnapshotVO snapshot = readNoticeSnapshot(confirmation.getReviewedSnapshot());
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

    public void markDraftExecuted(UUID draftId, Instant executedAt) {
        actionDraftMapper.updateStatus(draftId, STATUS_EXECUTED, executedAt);
    }

    private ActionDraftResponse buildDraftResponse(
            AuthenticatedActor actor, ActionDraftDO draft, List<DraftRevisionDO> revisions) {
        boolean isRisk = ACTION_SET_RISK_LEVEL.equals(draft.getActionType());
        List<DraftRevisionVO> revisionVos =
                revisions.stream()
                        .map(
                                r ->
                                        new DraftRevisionVO(
                                                r.getRevisionNo(),
                                                r.getEditorId(),
                                                r.getEditReason(),
                                                formatUtc(r.getCreatedAt()),
                                                isRisk
                                                        ? readRiskPayload(r.getPayload())
                                                        : readNoticePayload(r.getPayload())))
                        .toList();
        Object currentPayload = revisionVos.get(revisionVos.size() - 1).payload();
        AudiencePreviewVO preview =
                isRisk ? null : audienceResolver.resolvePreview((NoticeDraftPayloadVO) currentPayload);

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
                latestConfResp);
    }

    private ActionConfirmationResponse buildConfirmationResponse(
            AuthenticatedActor actor, ActionConfirmationDO confirmation, ActionDraftDO draft) {
        boolean isRisk = ACTION_SET_RISK_LEVEL.equals(confirmation.getActionType());
        Object snapshotObj =
                isRisk
                        ? readRiskSnapshot(confirmation.getReviewedSnapshot())
                        : readNoticeSnapshot(confirmation.getReviewedSnapshot());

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
                    receiptVo);
        }

        List<String> staleReasons = new ArrayList<>();
        if (isRisk) {
            ReviewedRiskSnapshotVO riskSnap = (ReviewedRiskSnapshotVO) snapshotObj;
            if (!actor.hasCampusGrant(riskSnap.incidentCampusId())) {
                staleReasons.add("CAMPUS_GRANT_REVOKED");
            }
            if (draft != null) {
                if (!confirmation.getRevisionNo().equals(draft.getCurrentRevisionNo())) {
                    staleReasons.add("DRAFT_SUPERSEDED");
                }
                if (STATUS_EXECUTED.equals(draft.getStatus())) {
                    staleReasons.add("TARGET_ALREADY_EXECUTED");
                }
                if (STATUS_DISMISSED.equals(draft.getStatus())) {
                    staleReasons.add("DRAFT_DISMISSED");
                }
            }
            RiskTargetLookupPort lookup = riskTargetLookupProvider.getIfAvailable();
            Optional<RiskIncidentTargetSnapshot> liveOpt =
                    lookup == null ? Optional.empty() : lookup.findIncidentTarget(confirmation.getTargetRef());
            if (liveOpt.isEmpty() || "CLOSED".equals(liveOpt.get().phase())) {
                staleReasons.add("INCIDENT_CLOSED");
            } else if (liveOpt.get().version() != confirmation.getExpectedTargetVersion()) {
                staleReasons.add("TARGET_VERSION_CHANGED");
            }
        } else {
            ReviewedNoticeSnapshotVO noticeSnap = (ReviewedNoticeSnapshotVO) snapshotObj;
            if (!hasAllCampusGrants(actor, noticeSnap.payload().campusIds())) {
                staleReasons.add("CAMPUS_GRANT_REVOKED");
            }
            if (draft != null) {
                if (!confirmation.getRevisionNo().equals(draft.getCurrentRevisionNo())) {
                    staleReasons.add("DRAFT_SUPERSEDED");
                }
                if (STATUS_EXECUTED.equals(draft.getStatus())) {
                    staleReasons.add("TARGET_ALREADY_EXISTS");
                }
                if (STATUS_DISMISSED.equals(draft.getStatus())) {
                    staleReasons.add("DRAFT_DISMISSED");
                }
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
                null);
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
                        "ACCESS_RISK_DRAFT_TARGET",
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
        String newRisk = raw.newRisk() == null ? "" : raw.newRisk().trim().toUpperCase(Locale.ROOT);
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

    private static boolean hasAllCampusGrants(AuthenticatedActor actor, List<UUID> campusIds) {
        if (!actor.isDutyAdmin() || campusIds == null || campusIds.isEmpty()) {
            return false;
        }
        return campusIds.stream().allMatch(actor::hasCampusGrant);
    }

    private static String normalizeActionType(String raw) {
        String normalized = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!NoticeAudienceResolver.ACTION_PUBLISH_NOTICE.equals(normalized)
                && !ACTION_SET_RISK_LEVEL.equals(normalized)) {
            throw BizException.validationError(
                    "当前仅支持 actionType = PUBLISH_NOTICE 或 SET_RISK_LEVEL");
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
            String actionType, UUID targetRef, Object payload, String editReason) {
        String canonical =
                "DRAFT:v1|"
                        + actionType
                        + "|"
                        + (targetRef == null ? "" : targetRef)
                        + "|"
                        + writeJson(payload)
                        + "|"
                        + (editReason == null ? "" : editReason);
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
