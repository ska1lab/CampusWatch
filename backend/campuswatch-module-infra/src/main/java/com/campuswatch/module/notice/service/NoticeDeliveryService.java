package com.campuswatch.module.notice.service;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.common.security.TokenDigester;
import com.campuswatch.module.confirmation.controller.vo.AudiencePreviewVO;
import com.campuswatch.module.confirmation.controller.vo.AudienceRecipientPreviewVO;
import com.campuswatch.module.confirmation.controller.vo.NoticeDraftPayloadVO;
import com.campuswatch.module.confirmation.service.ActionDraftService;
import com.campuswatch.module.confirmation.service.ConfirmationExecutionContext;
import com.campuswatch.module.confirmation.service.NoticeAudienceResolver;
import com.campuswatch.module.identity.service.IdentityAuthorizationService;
import com.campuswatch.module.notice.controller.vo.DeliveryRecipientsResponse;
import com.campuswatch.module.notice.controller.vo.NoticeDeliveriesResponse;
import com.campuswatch.module.notice.controller.vo.NoticeDeliveryVO;
import com.campuswatch.module.notice.controller.vo.NoticeHeaderVO;
import com.campuswatch.module.notice.controller.vo.NoticeListItemVO;
import com.campuswatch.module.notice.controller.vo.NoticeListResponse;
import com.campuswatch.module.notice.controller.vo.PublishNoticeDeliveryRequest;
import com.campuswatch.module.notice.controller.vo.PublishNoticeDeliveryResponse;
import com.campuswatch.module.notice.controller.vo.RecipientReceiptVO;
import com.campuswatch.module.notice.dal.NoticeDeliveryMapper;
import com.campuswatch.module.notice.dal.NoticeMapper;
import com.campuswatch.module.notice.dal.NoticeRecipientMapper;
import com.campuswatch.module.notice.dal.dataobject.DeliverySummaryRow;
import com.campuswatch.module.notice.dal.dataobject.NoticeDO;
import com.campuswatch.module.notice.dal.dataobject.NoticeDeliveryDO;
import com.campuswatch.module.notice.dal.dataobject.NoticeListRow;
import com.campuswatch.module.notice.dal.dataobject.NoticeRecipientDO;
import com.campuswatch.module.notice.dal.dataobject.RecipientReceiptRow;
import com.campuswatch.module.tracking.service.AuditTrailService;
import com.campuswatch.module.tracking.service.CommandReceiptRecord;
import com.campuswatch.module.tracking.service.CommandReceiptService;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Deterministic application service for confirmed notice publishing, idempotent replay handling,
 * notice/delivery queries, and per-recipient receipt auditing.
 */
@Service
public class NoticeDeliveryService {

    public static final String OP_PUBLISH_DELIVERY = "PUBLISH_NOTICE_DELIVERY";
    private static final Set<String> VALID_RECIPIENT_STATUSES =
            Set.of("ALL", "UNREAD", "READ_UNACKED", "ACKNOWLEDGED");

    private final NoticeMapper noticeMapper;
    private final NoticeDeliveryMapper noticeDeliveryMapper;
    private final NoticeRecipientMapper noticeRecipientMapper;
    private final ActionDraftService actionDraftService;
    private final NoticeAudienceResolver audienceResolver;
    private final IdentityAuthorizationService identityAuthorizationService;
    private final CommandReceiptService commandReceiptService;
    private final AuditTrailService auditTrailService;
    private final TransactionOperations transactionOperations;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public NoticeDeliveryService(
            NoticeMapper noticeMapper,
            NoticeDeliveryMapper noticeDeliveryMapper,
            NoticeRecipientMapper noticeRecipientMapper,
            ActionDraftService actionDraftService,
            NoticeAudienceResolver audienceResolver,
            IdentityAuthorizationService identityAuthorizationService,
            CommandReceiptService commandReceiptService,
            AuditTrailService auditTrailService,
            TransactionOperations transactionOperations,
            ObjectMapper objectMapper,
            Clock clock) {
        this.noticeMapper = noticeMapper;
        this.noticeDeliveryMapper = noticeDeliveryMapper;
        this.noticeRecipientMapper = noticeRecipientMapper;
        this.actionDraftService = actionDraftService;
        this.audienceResolver = audienceResolver;
        this.identityAuthorizationService = identityAuthorizationService;
        this.commandReceiptService = commandReceiptService;
        this.auditTrailService = auditTrailService;
        this.transactionOperations = transactionOperations;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public PublishNoticeDeliveryResponse publishDelivery(
            AuthenticatedActor actor,
            UUID noticeId,
            PublishNoticeDeliveryRequest request,
            String idempotencyKey,
            String traceId) {
        identityAuthorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        String normalizedKey = requireIdempotencyKey(idempotencyKey);
        String deliveryKind = normalizeDeliveryKind(request.deliveryKind());
        String requestDigest =
                computePublishDigest(
                        noticeId,
                        deliveryKind,
                        request.confirmationId(),
                        request.expectedNoticeVersion());

        try {
            return transactionOperations.execute(
                    status ->
                            executePublishInTransaction(
                                    actor,
                                    noticeId,
                                    deliveryKind,
                                    request,
                                    normalizedKey,
                                    requestDigest,
                                    traceId));
        } catch (DataIntegrityViolationException ex) {
            return handleConcurrentIntegrityConflict(
                    actor, noticeId, request, normalizedKey, requestDigest, traceId);
        }
    }

    private PublishNoticeDeliveryResponse executePublishInTransaction(
            AuthenticatedActor actor,
            UUID noticeId,
            String deliveryKind,
            PublishNoticeDeliveryRequest request,
            String idempotencyKey,
            String requestDigest,
            String traceId) {
        // Lock the confirmation row first so concurrent retries on the same confirmation serialize cleanly
        Optional<ConfirmationExecutionContext> confOpt =
                actionDraftService.lockConfirmationForExecution(request.confirmationId());

        Optional<CommandReceiptRecord> existingByKey =
                commandReceiptService.findByActorOperationAndKey(
                        actor.accountId(), OP_PUBLISH_DELIVERY, idempotencyKey);
        if (existingByKey.isPresent()) {
            CommandReceiptRecord receipt = existingByKey.get();
            if (!requestDigest.equals(receipt.requestDigest())) {
                auditTrailService.recordAttempt(
                        traceId,
                        actor.accountId(),
                        null,
                        OP_PUBLISH_DELIVERY,
                        noticeId,
                        request.confirmationId(),
                        "REJECTED",
                        ErrorCode.IDEMPOTENCY_CONFLICT);
                throw BizException.conflict(
                        ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的发布请求内容");
            }
            return buildReplayResponse(actor, receipt);
        }

        Optional<CommandReceiptRecord> existingByConf =
                commandReceiptService.findByConfirmationId(request.confirmationId());
        if (existingByConf.isPresent()) {
            CommandReceiptRecord receipt = existingByConf.get();
            if (receipt.actorId().equals(actor.accountId())
                    && receipt.requestDigest().equals(requestDigest)) {
                return buildReplayResponse(actor, receipt);
            }
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    null,
                    OP_PUBLISH_DELIVERY,
                    noticeId,
                    request.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(
                    ErrorCode.STALE_CONFIRMATION, "该确认凭据已被使用或与当前目标不匹配");
        }

        if (confOpt.isEmpty()) {
            throw BizException.notFound("确认凭据不存在");
        }
        ConfirmationExecutionContext conf = confOpt.get();
        NoticeDraftPayloadVO payload = conf.reviewedSnapshot().payload();
        UUID singleCampus = singleCampusOrNull(payload.campusIds());

        if (!deliveryKind.equals(payload.deliveryKind())) {
            throw BizException.conflict(ErrorCode.STALE_CONFIRMATION, "投递类型与确认快照不一致");
        }

        if (!conf.actorId().equals(actor.accountId())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    singleCampus,
                    OP_PUBLISH_DELIVERY,
                    noticeId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.FORBIDDEN);
            throw BizException.forbidden("不能使用其他管理员的确认凭据执行发布");
        }
        if (!NoticeAudienceResolver.ACTION_PUBLISH_NOTICE.equals(conf.actionType())
                || !conf.targetRef().equals(noticeId)) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    singleCampus,
                    OP_PUBLISH_DELIVERY,
                    noticeId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(
                    ErrorCode.STALE_CONFIRMATION, "确认凭据与所发布的通知目标或动作不匹配");
        }
        if (conf.expectedTargetVersion() != request.expectedNoticeVersion()) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    singleCampus,
                    OP_PUBLISH_DELIVERY,
                    noticeId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(
                    ErrorCode.VERSION_CONFLICT, "提交的目标通知版本与已确认版本不一致");
        }
        if (conf.confirmedRevisionNo() != conf.currentDraftRevisionNo()
                || ActionDraftService.STATUS_DISMISSED.equals(conf.draftStatus())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    singleCampus,
                    OP_PUBLISH_DELIVERY,
                    noticeId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(
                    ErrorCode.STALE_CONFIRMATION, "草案已被更新或驳回，请重新核对并确认");
        }
        if (actionDraftService.hasInvalidCriticalCitations(
                conf.draftId(), conf.confirmedRevisionNo())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    singleCampus,
                    OP_PUBLISH_DELIVERY,
                    noticeId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(
                    ErrorCode.STALE_CONFIRMATION,
                    "确认凭据依赖的关键条款已失效或发生实质变更，请重新检索现行预案、修订草案并重新确认");
        }

        try {
            identityAuthorizationService.requireAllAdminCampusGrants(
                    actor, new LinkedHashSet<>(payload.campusIds()));
        } catch (BizException ex) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    singleCampus,
                    OP_PUBLISH_DELIVERY,
                    noticeId,
                    conf.confirmationId(),
                    "REJECTED",
                    ex.getCode());
            throw ex;
        }

        if (!NoticeAudienceResolver.DELIVERY_INITIAL.equals(deliveryKind)) {
            return executeCorrection(actor, noticeId, deliveryKind, request, idempotencyKey,
                    requestDigest, conf, payload, singleCampus);
        }

        if (request.expectedNoticeVersion() != 0L || noticeMapper.selectById(noticeId) != null) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    singleCampus,
                    OP_PUBLISH_DELIVERY,
                    noticeId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "该通知已完成初始发布，不能重复初始投递");
        }

        AudiencePreviewVO liveAudience = audienceResolver.resolvePreview(payload);
        if (liveAudience.totalCount() <= 0) {
            throw BizException.validationError("当前交集范围内暂无启用中的收件人");
        }
        if (!liveAudience.audienceDigest().equals(conf.audienceDigest())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    singleCampus,
                    OP_PUBLISH_DELIVERY,
                    noticeId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(
                    ErrorCode.STALE_CONFIRMATION, "确认后收件人名单或校区目录已发生变化，请重新核对名单并确认");
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        NoticeDO notice = new NoticeDO();
        notice.setId(noticeId);
        notice.setKind(payload.noticeKind());
        notice.setTitle(payload.title());
        notice.setIssuedBy(actor.accountId());
        notice.setFirstPublishedAt(now);
        notice.setVersion(1L);
        noticeMapper.insertNotice(notice);

        UUID deliveryId = UUID.randomUUID();
        boolean needsAck = Boolean.TRUE.equals(payload.needsAck());
        Map<String, Object> audienceRuleMap = new LinkedHashMap<>();
        audienceRuleMap.put(
                "campusIds", payload.campusIds().stream().map(UUID::toString).toList());
        audienceRuleMap.put(
                "targetRoles", payload.targetRoles().stream().map(Enum::name).toList());
        audienceRuleMap.put("audienceDigest", liveAudience.audienceDigest());
        String audienceRuleJson = writeJson(audienceRuleMap);

        NoticeDeliveryDO delivery = new NoticeDeliveryDO();
        delivery.setId(deliveryId);
        delivery.setNoticeId(noticeId);
        delivery.setSeq(1);
        delivery.setKind(deliveryKind);
        delivery.setParentDeliveryId(null);
        delivery.setTitle(payload.title());
        delivery.setBody(payload.body());
        delivery.setAudienceRule(audienceRuleJson);
        delivery.setNeedsAck(needsAck);
        delivery.setConfirmationId(conf.confirmationId());
        delivery.setPublishedBy(actor.accountId());
        delivery.setPublishedAt(now);
        noticeDeliveryMapper.insertDelivery(delivery);

        for (AudienceRecipientPreviewVO recipient : liveAudience.recipients()) {
            NoticeRecipientDO row = new NoticeRecipientDO();
            row.setDeliveryId(deliveryId);
            row.setAccountId(recipient.accountId());
            row.setCampusAtPublish(recipient.campusId());
            row.setRoleAtPublish(recipient.role().name());
            row.setReadAt(null);
            row.setAcknowledgedAt(null);
            noticeRecipientMapper.insertRecipient(row);
        }

        Map<String, Object> factDetails = new LinkedHashMap<>();
        factDetails.put("noticeId", noticeId.toString());
        factDetails.put("deliveryId", deliveryId.toString());
        factDetails.put("seq", 1);
        factDetails.put("noticeKind", payload.noticeKind());
        factDetails.put("deliveryKind", deliveryKind);
        factDetails.put("needsAck", needsAck);
        factDetails.put("recipientCount", liveAudience.totalCount());
        factDetails.put(
                "campusIds", payload.campusIds().stream().map(UUID::toString).toList());
        factDetails.put(
                "targetRoles", payload.targetRoles().stream().map(Enum::name).toList());
        auditTrailService.recordFact(
                "NOTICE",
                noticeId,
                1L,
                1,
                "NOTICE_PUBLISHED",
                singleCampus,
                actor.accountId(),
                now,
                null,
                "PUBLISHED",
                conf.confirmationId(),
                "ADMIN",
                writeJson(factDetails));

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("noticeId", noticeId.toString());
        summary.put("deliveryId", deliveryId.toString());
        summary.put("seq", 1);
        summary.put("recipientCount", liveAudience.totalCount());
        CommandReceiptRecord receipt =
                commandReceiptService.recordReceipt(
                        actor.accountId(),
                        OP_PUBLISH_DELIVERY,
                        idempotencyKey,
                        requestDigest,
                        conf.confirmationId(),
                        deliveryId,
                        writeJson(summary),
                        now);

        actionDraftService.markDraftExecuted(conf.draftId(), now);

        NoticeHeaderVO headerVo =
                new NoticeHeaderVO(
                        noticeId,
                        notice.getKind(),
                        notice.getTitle(),
                        actor.accountId(),
                        actor.displayName(),
                        formatUtc(now),
                        1L);
        NoticeDeliveryVO deliveryVo =
                new NoticeDeliveryVO(
                        deliveryId,
                        noticeId,
                        1,
                        deliveryKind,
                        null,
                        payload.title(),
                        payload.body(),
                        needsAck,
                        conf.confirmationId(),
                        actor.accountId(),
                        actor.displayName(),
                        formatUtc(now),
                        payload.campusIds(),
                        payload.targetRoles(),
                        liveAudience.totalCount(),
                        0L,
                        0L);
        return new PublishNoticeDeliveryResponse(false, receipt.receiptId(), headerVo, deliveryVo);
    }

    private PublishNoticeDeliveryResponse executeCorrection(
            AuthenticatedActor actor, UUID noticeId, String deliveryKind,
            PublishNoticeDeliveryRequest request, String key, String digest,
            ConfirmationExecutionContext conf, NoticeDraftPayloadVO payload, UUID singleCampus) {
        NoticeDO notice = noticeMapper.selectByIdForUpdate(noticeId);
        if (notice == null) {
            throw BizException.notFound("原通知不存在");
        }
        List<DeliverySummaryRow> deliveries = noticeDeliveryMapper.selectSummariesByNoticeId(noticeId);
        if (deliveries.isEmpty() || notice.getVersion().longValue() != request.expectedNoticeVersion()
                || "RETRACTION".equals(deliveries.get(0).getKind())) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "通知版本已变化或已撤回");
        }
        AudiencePreviewVO original = audienceResolver.resolvePreview(payload, noticeId, actor);
        if (!original.audienceDigest().equals(conf.audienceDigest())) {
            throw BizException.conflict(ErrorCode.STALE_CONFIRMATION, "原投递名单与已确认快照不一致");
        }
        DeliverySummaryRow initial = deliveries.stream()
                .filter(d -> NoticeAudienceResolver.DELIVERY_INITIAL.equals(d.getKind()))
                .findFirst().orElseThrow(() -> BizException.notFound("原投递不存在"));
        DeliverySummaryRow parent = deliveries.get(0);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        UUID deliveryId = UUID.randomUUID();
        int seq = parent.getSeq() + 1;
        NoticeDeliveryDO delivery = new NoticeDeliveryDO();
        delivery.setId(deliveryId);
        delivery.setNoticeId(noticeId);
        delivery.setSeq(seq);
        delivery.setKind(deliveryKind);
        delivery.setParentDeliveryId(parent.getDeliveryId());
        delivery.setTitle(payload.title());
        delivery.setBody(payload.body());
        delivery.setAudienceRule(initial.getAudienceRule());
        delivery.setNeedsAck(Boolean.TRUE.equals(payload.needsAck()));
        delivery.setConfirmationId(conf.confirmationId());
        delivery.setPublishedBy(actor.accountId());
        delivery.setPublishedAt(now);
        noticeDeliveryMapper.insertDelivery(delivery);
        int count = noticeRecipientMapper.copyInitialRecipients(initial.getDeliveryId(), deliveryId);
        if (count != original.totalCount() || noticeMapper.bumpVersion(noticeId, notice.getVersion()) != 1) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "原名单或通知版本已变化");
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("noticeId", noticeId.toString());
        details.put("deliveryId", deliveryId.toString());
        details.put("seq", seq);
        details.put("deliveryKind", deliveryKind);
        details.put("recipientCount", count);
        auditTrailService.recordFact("NOTICE", noticeId, notice.getVersion() + 1, 1,
                "CORRECTION".equals(deliveryKind) ? "NOTICE_CORRECTED" : "NOTICE_RETRACTED",
                singleCampus, actor.accountId(), now, "PUBLISHED", deliveryKind,
                conf.confirmationId(), "ADMIN", writeJson(details));
        CommandReceiptRecord receipt = commandReceiptService.recordReceipt(actor.accountId(),
                OP_PUBLISH_DELIVERY, key, digest, conf.confirmationId(), deliveryId, writeJson(details), now);
        actionDraftService.markDraftExecuted(conf.draftId(), now);
        NoticeListRow header = noticeMapper.selectHeaderById(noticeId);
        DeliverySummaryRow published = noticeDeliveryMapper.selectSummaryByDeliveryId(deliveryId);
        return new PublishNoticeDeliveryResponse(false, receipt.receiptId(), toHeaderVo(header), toDeliveryVo(published));
    }

    private PublishNoticeDeliveryResponse handleConcurrentIntegrityConflict(
            AuthenticatedActor actor,
            UUID noticeId,
            PublishNoticeDeliveryRequest request,
            String idempotencyKey,
            String requestDigest,
            String traceId) {
        Optional<CommandReceiptRecord> byKey =
                commandReceiptService.findByActorOperationAndKey(
                        actor.accountId(), OP_PUBLISH_DELIVERY, idempotencyKey);
        if (byKey.isPresent()) {
            CommandReceiptRecord receipt = byKey.get();
            if (!requestDigest.equals(receipt.requestDigest())) {
                auditTrailService.recordAttempt(
                        traceId,
                        actor.accountId(),
                        null,
                        OP_PUBLISH_DELIVERY,
                        noticeId,
                        request.confirmationId(),
                        "REJECTED",
                        ErrorCode.IDEMPOTENCY_CONFLICT);
                throw BizException.conflict(
                        ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的发布请求内容");
            }
            return buildReplayResponse(actor, receipt);
        }

        Optional<CommandReceiptRecord> byConf =
                commandReceiptService.findByConfirmationId(request.confirmationId());
        if (byConf.isPresent()) {
            CommandReceiptRecord receipt = byConf.get();
            if (receipt.actorId().equals(actor.accountId())
                    && receipt.requestDigest().equals(requestDigest)) {
                return buildReplayResponse(actor, receipt);
            }
            throw BizException.conflict(
                    ErrorCode.STALE_CONFIRMATION, "该确认凭据已被使用或与当前目标不匹配");
        }
        throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "并发发布冲突，请查询确认回执后重试");
    }

    private PublishNoticeDeliveryResponse buildReplayResponse(
            AuthenticatedActor actor, CommandReceiptRecord receipt) {
        DeliverySummaryRow deliveryRow =
                noticeDeliveryMapper.selectSummaryByDeliveryId(receipt.resultRef());
        if (deliveryRow == null) {
            throw new IllegalStateException(
                    "Committed delivery not found for receipt " + receipt.receiptId());
        }
        AudienceRuleParsed parsedRule = parseAudienceRule(deliveryRow.getAudienceRule());
        identityAuthorizationService.requireAllAdminCampusGrants(
                actor, new LinkedHashSet<>(parsedRule.campusIds()));
        NoticeListRow headerRow = noticeMapper.selectHeaderById(deliveryRow.getNoticeId());
        if (headerRow == null) {
            throw new IllegalStateException("Committed notice not found for delivery");
        }
        return new PublishNoticeDeliveryResponse(
                true, receipt.receiptId(), toHeaderVo(headerRow), toDeliveryVo(deliveryRow));
    }

    public NoticeListResponse listNotices(
            AuthenticatedActor actor, UUID campusId, String kind, int page, int size) {
        identityAuthorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        validatePagination(page, size, 100);
        String normalizedKind = normalizeOptionalNoticeKind(kind);

        Set<UUID> effectiveCampuses = resolveAdminFilterCampuses(actor, campusId);
        if (effectiveCampuses.isEmpty()) {
            return new NoticeListResponse(page, size, 0L, List.of());
        }
        List<String> campusIdStrings =
                effectiveCampuses.stream().map(UUID::toString).sorted().toList();
        int offset = (page - 1) * size;
        List<NoticeListRow> rows =
                noticeMapper.selectVisibleNoticeList(campusIdStrings, normalizedKind, size, offset);
        long total = noticeMapper.countVisibleNotices(campusIdStrings, normalizedKind);

        List<NoticeListItemVO> items = rows.stream().map(this::toNoticeListItem).toList();
        return new NoticeListResponse(page, size, total, items);
    }

    public NoticeDeliveriesResponse listNoticeDeliveries(AuthenticatedActor actor, UUID noticeId) {
        identityAuthorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        NoticeListRow headerRow = noticeMapper.selectHeaderById(noticeId);
        if (headerRow == null) {
            throw BizException.notFound("通知不存在");
        }
        List<DeliverySummaryRow> deliveries =
                noticeDeliveryMapper.selectSummariesByNoticeId(noticeId);
        if (deliveries.isEmpty() || !isNoticeVisibleToAdmin(actor, deliveries)) {
            throw BizException.notFound("通知不存在或不在当前管理校区范围内");
        }
        List<NoticeDeliveryVO> items = deliveries.stream().map(this::toDeliveryVo).toList();
        return new NoticeDeliveriesResponse(toHeaderVo(headerRow), items);
    }

    public DeliveryRecipientsResponse listDeliveryRecipients(
            AuthenticatedActor actor,
            UUID noticeId,
            UUID deliveryId,
            UUID campusId,
            String status,
            int page,
            int size) {
        identityAuthorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        validatePagination(page, size, 200);
        String normalizedStatus = normalizeRecipientStatus(status);

        DeliverySummaryRow deliveryRow =
                noticeDeliveryMapper.selectSummaryByNoticeAndDeliveryId(noticeId, deliveryId);
        if (deliveryRow == null) {
            throw BizException.notFound("投递记录不存在或不属于该通知");
        }
        AudienceRuleParsed parsedRule = parseAudienceRule(deliveryRow.getAudienceRule());
        boolean hasOverlap =
                parsedRule.campusIds().stream().anyMatch(actor::hasCampusGrant);
        if (!hasOverlap) {
            throw BizException.notFound("投递记录不存在或不在当前管理校区范围内");
        }

        Set<UUID> allowedCampuses = resolveAdminFilterCampuses(actor, campusId);
        int offset = (page - 1) * size;
        List<RecipientReceiptRow> rows =
                noticeRecipientMapper.selectRecipientPage(
                        deliveryId, allowedCampuses, normalizedStatus, size, offset);
        long filteredTotal =
                noticeRecipientMapper.countRecipientPage(
                        deliveryId, allowedCampuses, normalizedStatus);

        long totalInScope =
                noticeRecipientMapper.countRecipientPage(deliveryId, allowedCampuses, "ALL");
        long unreadInScope =
                noticeRecipientMapper.countRecipientPage(deliveryId, allowedCampuses, "UNREAD");
        long ackedInScope =
                noticeRecipientMapper.countRecipientPage(
                        deliveryId, allowedCampuses, "ACKNOWLEDGED");
        long readInScope = totalInScope - unreadInScope;

        List<RecipientReceiptVO> items =
                rows.stream()
                        .map(
                                r ->
                                        new RecipientReceiptVO(
                                                r.getAccountId(),
                                                r.getLogin(),
                                                r.getDisplayName(),
                                                r.getCampusAtPublish(),
                                                r.getCampusCode(),
                                                r.getCampusName(),
                                                ActorRole.valueOf(r.getRoleAtPublish()),
                                                formatNullableUtc(r.getReadAt()),
                                                formatNullableUtc(r.getAcknowledgedAt())))
                        .toList();

        return new DeliveryRecipientsResponse(
                noticeId,
                deliveryId,
                deliveryRow.getSeq(),
                Boolean.TRUE.equals(deliveryRow.getNeedsAck()),
                totalInScope,
                readInScope,
                ackedInScope,
                page,
                size,
                filteredTotal,
                items);
    }

    private Set<UUID> resolveAdminFilterCampuses(AuthenticatedActor actor, UUID requestedCampusId) {
        if (requestedCampusId != null) {
            identityAuthorizationService.requireAdminCampusGrant(actor, requestedCampusId);
            return Set.of(requestedCampusId);
        }
        return actor.authorizedCampusIds();
    }

    private boolean isNoticeVisibleToAdmin(
            AuthenticatedActor actor, List<DeliverySummaryRow> deliveries) {
        for (DeliverySummaryRow delivery : deliveries) {
            AudienceRuleParsed rule = parseAudienceRule(delivery.getAudienceRule());
            if (rule.campusIds().stream().anyMatch(actor::hasCampusGrant)) {
                return true;
            }
        }
        return false;
    }

    private NoticeHeaderVO toHeaderVo(NoticeListRow row) {
        return new NoticeHeaderVO(
                row.getNoticeId(),
                row.getKind(),
                row.getTitle(),
                row.getIssuedBy(),
                row.getIssuedByName(),
                formatUtc(row.getFirstPublishedAt()),
                row.getVersion() == null ? 1L : row.getVersion());
    }

    private NoticeDeliveryVO toDeliveryVo(DeliverySummaryRow row) {
        AudienceRuleParsed rule = parseAudienceRule(row.getAudienceRule());
        return new NoticeDeliveryVO(
                row.getDeliveryId(),
                row.getNoticeId(),
                row.getSeq(),
                row.getKind(),
                row.getParentDeliveryId(),
                row.getTitle(),
                row.getBody(),
                Boolean.TRUE.equals(row.getNeedsAck()),
                row.getConfirmationId(),
                row.getPublishedBy(),
                row.getPublishedByName(),
                formatUtc(row.getPublishedAt()),
                rule.campusIds(),
                rule.targetRoles(),
                safeLong(row.getTotalRecipients()),
                safeLong(row.getReadCount()),
                safeLong(row.getAcknowledgedCount()));
    }

    private NoticeListItemVO toNoticeListItem(NoticeListRow row) {
        AudienceRuleParsed rule = parseAudienceRule(row.getAudienceRule());
        return new NoticeListItemVO(
                row.getNoticeId(),
                row.getKind(),
                row.getTitle(),
                row.getIssuedBy(),
                row.getIssuedByName(),
                formatUtc(row.getFirstPublishedAt()),
                row.getVersion() == null ? 1L : row.getVersion(),
                row.getLatestDeliveryId(),
                row.getLatestSeq() == null ? 1 : row.getLatestSeq(),
                row.getLatestDeliveryKind(),
                Boolean.TRUE.equals(row.getNeedsAck()),
                rule.campusIds(),
                rule.targetRoles(),
                safeLong(row.getTotalRecipients()),
                safeLong(row.getReadCount()),
                safeLong(row.getAcknowledgedCount()));
    }

    private record AudienceRuleParsed(List<UUID> campusIds, List<ActorRole> targetRoles) {}

    private AudienceRuleParsed parseAudienceRule(String json) {
        if (json == null || json.isBlank()) {
            return new AudienceRuleParsed(List.of(), List.of());
        }
        try {
            JsonNode root = objectMapper.readTree(json);
            List<UUID> campusIds =
                    root.path("campusIds").isArray()
                            ? streamArray(root.path("campusIds")).stream()
                                    .map(UUID::fromString)
                                    .toList()
                            : List.of();
            List<ActorRole> roles =
                    root.path("targetRoles").isArray()
                            ? streamArray(root.path("targetRoles")).stream()
                                    .map(ActorRole::valueOf)
                                    .toList()
                            : List.of();
            return new AudienceRuleParsed(campusIds, roles);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse delivery audience_rule JSON", ex);
        }
    }

    private static List<String> streamArray(JsonNode arrayNode) {
        java.util.ArrayList<String> list = new java.util.ArrayList<>();
        for (JsonNode child : arrayNode) {
            list.add(child.asText());
        }
        return list;
    }

    private static String requireIdempotencyKey(String raw) {
        if (raw == null || raw.isBlank()) {
            throw BizException.validationError("必须提供非空的 Idempotency-Key 请求头");
        }
        String trimmed = raw.trim();
        if (trimmed.length() > 128) {
            throw BizException.validationError("Idempotency-Key 长度不能超过 128 字符");
        }
        return trimmed;
    }

    private static String normalizeDeliveryKind(String raw) {
        String normalized = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!Set.of(NoticeAudienceResolver.DELIVERY_INITIAL, "CORRECTION", "RETRACTION").contains(normalized)) {
            throw BizException.validationError("投递类型仅支持 INITIAL、CORRECTION 或 RETRACTION");
        }
        return normalized;
    }

    private static String normalizeOptionalNoticeKind(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if (!NoticeAudienceResolver.VALID_NOTICE_KINDS.contains(normalized)) {
            throw BizException.validationError("kind 仅支持 WARNING 或 GENERAL");
        }
        return normalized;
    }

    private static String normalizeRecipientStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return "ALL";
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if (!VALID_RECIPIENT_STATUSES.contains(normalized)) {
            throw BizException.validationError(
                    "status 仅支持 ALL、UNREAD、READ_UNACKED 或 ACKNOWLEDGED");
        }
        return normalized;
    }

    private static void validatePagination(int page, int size, int maxSize) {
        if (page < 1) {
            throw BizException.validationError("page 必须 >= 1");
        }
        if (size < 1 || size > maxSize) {
            throw BizException.validationError("size 必须在 1–" + maxSize + " 之间");
        }
    }

    private static String computePublishDigest(
            UUID noticeId, String deliveryKind, UUID confirmationId, long expectedVersion) {
        return TokenDigester.sha256Hex(
                "PUBLISH_DELIVERY:v1|"
                        + noticeId
                        + "|"
                        + deliveryKind
                        + "|"
                        + confirmationId
                        + "|"
                        + expectedVersion);
    }

    private static UUID singleCampusOrNull(List<UUID> campusIds) {
        return campusIds != null && campusIds.size() == 1 ? campusIds.get(0) : null;
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize JSON", ex);
        }
    }

    private static long safeLong(Long value) {
        return value == null ? 0L : value;
    }

    private static String formatUtc(Instant instant) {
        return DateTimeFormatter.ISO_INSTANT.format(instant);
    }

    private static String formatNullableUtc(Instant instant) {
        return instant == null ? null : DateTimeFormatter.ISO_INSTANT.format(instant);
    }
}
