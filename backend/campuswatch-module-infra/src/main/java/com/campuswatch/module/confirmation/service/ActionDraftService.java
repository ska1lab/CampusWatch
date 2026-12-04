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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Manages manual action drafts, append-only revisions, human confirmations, and live confirmation
 * staleness checks. Never mutates formal notice/delivery tables directly.
 */
@Service
public class ActionDraftService {

    public static final String ORIGIN_MANUAL = "MANUAL";
    public static final String STATUS_DRAFT = "DRAFT";
    public static final String STATUS_CONFIRMED = "CONFIRMED";
    public static final String STATUS_EXECUTED = "EXECUTED";
    public static final String STATUS_DISMISSED = "DISMISSED";

    public static final String CONF_PENDING = "PENDING";
    public static final String CONF_EXECUTED = "EXECUTED";
    public static final String CONF_STALE = "STALE";

    private static final String OP_CREATE_DRAFT = "CREATE_ACTION_DRAFT";
    private static final String OP_CONFIRM_DRAFT = "CONFIRM_ACTION_DRAFT";

    private final ActionDraftMapper actionDraftMapper;
    private final DraftRevisionMapper draftRevisionMapper;
    private final ActionConfirmationMapper actionConfirmationMapper;
    private final NoticeAudienceResolver audienceResolver;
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
            IdentityAuthorizationService identityAuthorizationService,
            CommandReceiptService commandReceiptService,
            AuditTrailService auditTrailService,
            ObjectMapper objectMapper,
            Clock clock) {
        this.actionDraftMapper = actionDraftMapper;
        this.draftRevisionMapper = draftRevisionMapper;
        this.actionConfirmationMapper = actionConfirmationMapper;
        this.audienceResolver = audienceResolver;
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
        NoticeDraftPayloadVO normalized =
                audienceResolver.normalizeAndValidatePayload(request.payload());
        audienceResolver.requireExistingCampuses(normalized.campusIds());
        requireAuthorizedCampusesWithAttempt(
                actor, normalized.campusIds(), OP_CREATE_DRAFT, null, null, traceId);

        String normalizedKey = normalizeOptionalKey(idempotencyKey);
        String editReason = normalizeOptionalReason(request.editReason());
        String requestDigest = computeDraftRequestDigest(actionType, normalized, editReason);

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
        draft.setActionType(actionType);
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
        NoticeDraftPayloadVO currentPayload =
                readPayload(revisions.get(revisions.size() - 1).getPayload());
        if (!hasAllCampusGrants(actor, currentPayload.campusIds())) {
            throw BizException.notFound("草案不存在或不在当前管理校区范围内");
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
        NoticeDraftPayloadVO previousPayload =
                readPayload(existingRevisions.get(existingRevisions.size() - 1).getPayload());
        if (!hasAllCampusGrants(actor, previousPayload.campusIds())) {
            throw BizException.notFound("草案不存在或不在当前管理校区范围内");
        }
        if (STATUS_EXECUTED.equals(draft.getStatus()) || STATUS_DISMISSED.equals(draft.getStatus())) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "草案已执行或已驳回，无法继续修订");
        }
        if (!request.expectedRevisionNo().equals(draft.getCurrentRevisionNo())) {
            throw BizException.conflict(
                    ErrorCode.VERSION_CONFLICT,
                    "草案修订版本冲突：当前最新版本为 " + draft.getCurrentRevisionNo());
        }

        NoticeDraftPayloadVO normalized =
                audienceResolver.normalizeAndValidatePayload(request.payload());
        audienceResolver.requireExistingCampuses(normalized.campusIds());
        requireAuthorizedCampusesWithAttempt(
                actor,
                normalized.campusIds(),
                "REVISE_ACTION_DRAFT",
                draft.getTargetRef(),
                null,
                traceId);

        int newRevisionNo = draft.getCurrentRevisionNo() + 1;
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        DraftRevisionDO revision = new DraftRevisionDO();
        revision.setDraftId(draftId);
        revision.setRevisionNo(newRevisionNo);
        revision.setPayload(writeJson(normalized));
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
        NoticeDraftPayloadVO payload = readPayload(revision.getPayload());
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

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        UUID confirmationId = UUID.randomUUID();

        ActionConfirmationDO confirmation = new ActionConfirmationDO();
        confirmation.setId(confirmationId);
        confirmation.setActorId(actor.accountId());
        confirmation.setActionType(draft.getActionType());
        confirmation.setTargetRef(draft.getTargetRef());
        confirmation.setExpectedTargetVersion(request.expectedTargetVersion());
        confirmation.setDraftId(draftId);
        confirmation.setRevisionNo(request.revisionNo());
        confirmation.setSelectedItemIds("[]");
        confirmation.setReviewedDigest(reviewedDigest);
        confirmation.setAudienceDigest(liveAudience.audienceDigest());
        confirmation.setReviewedSnapshot(writeJson(snapshot));
        confirmation.setConfirmedAt(now);
        actionConfirmationMapper.insertConfirmation(confirmation);

        actionDraftMapper.updateStatus(draftId, STATUS_CONFIRMED, now);
        draft.setStatus(STATUS_CONFIRMED);

        if (normalizedKey != null) {
            commandReceiptService.recordReceipt(
                    actor.accountId(),
                    OP_CONFIRM_DRAFT,
                    normalizedKey,
                    requestDigest,
                    null,
                    confirmationId,
                    writeJson(Map.of("confirmationId", confirmationId, "draftId", draftId)),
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
        ReviewedNoticeSnapshotVO snapshot = readSnapshot(confirmation.getReviewedSnapshot());
        boolean isOwner = confirmation.getActorId().equals(actor.accountId());
        boolean hasScope = hasAllCampusGrants(actor, snapshot.payload().campusIds());
        if (!isOwner && !hasScope) {
            throw BizException.notFound("确认凭据不存在或不在当前管理校区范围内");
        }
        ActionDraftDO draft = actionDraftMapper.selectById(confirmation.getDraftId());
        return buildConfirmationResponse(actor, confirmation, draft);
    }

    /**
     * Locks an action confirmation row FOR UPDATE for atomic domain execution (e.g., notice publish).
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
        ReviewedNoticeSnapshotVO snapshot = readSnapshot(confirmation.getReviewedSnapshot());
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

    public void markDraftExecuted(UUID draftId, Instant executedAt) {
        actionDraftMapper.updateStatus(draftId, STATUS_EXECUTED, executedAt);
    }

    private ActionDraftResponse buildDraftResponse(
            AuthenticatedActor actor, ActionDraftDO draft, List<DraftRevisionDO> revisions) {
        List<DraftRevisionVO> revisionVos =
                revisions.stream()
                        .map(
                                r ->
                                        new DraftRevisionVO(
                                                r.getRevisionNo(),
                                                r.getEditorId(),
                                                r.getEditReason(),
                                                formatUtc(r.getCreatedAt()),
                                                readPayload(r.getPayload())))
                        .toList();
        NoticeDraftPayloadVO currentPayload =
                revisionVos.get(revisionVos.size() - 1).payload();
        AudiencePreviewVO preview = audienceResolver.resolvePreview(currentPayload);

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
        ReviewedNoticeSnapshotVO snapshot = readSnapshot(confirmation.getReviewedSnapshot());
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
                    snapshot,
                    receiptVo);
        }

        List<String> staleReasons = new ArrayList<>();
        if (!hasAllCampusGrants(actor, snapshot.payload().campusIds())) {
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
        AudiencePreviewVO liveAudience = audienceResolver.resolvePreview(snapshot.payload());
        if (!liveAudience.audienceDigest().equals(confirmation.getAudienceDigest())) {
            staleReasons.add("AUDIENCE_CHANGED");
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
                snapshot,
                null);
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
        if (!NoticeAudienceResolver.ACTION_PUBLISH_NOTICE.equals(normalized)) {
            throw BizException.validationError("S02 仅支持 actionType = PUBLISH_NOTICE");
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

    private String computeDraftRequestDigest(
            String actionType, NoticeDraftPayloadVO payload, String editReason) {
        String canonical =
                "DRAFT:v1|"
                        + actionType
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

    private NoticeDraftPayloadVO readPayload(String json) {
        try {
            return objectMapper.readValue(json, NoticeDraftPayloadVO.class);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to deserialize draft payload", ex);
        }
    }

    private ReviewedNoticeSnapshotVO readSnapshot(String json) {
        try {
            return objectMapper.readValue(json, ReviewedNoticeSnapshotVO.class);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to deserialize reviewed snapshot", ex);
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
