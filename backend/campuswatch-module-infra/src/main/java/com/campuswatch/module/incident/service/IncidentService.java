package com.campuswatch.module.incident.service;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.common.security.TokenDigester;
import com.campuswatch.module.confirmation.controller.vo.RiskBasisRefVO;
import com.campuswatch.module.confirmation.controller.vo.RiskDecisionDraftPayloadVO;
import com.campuswatch.module.confirmation.service.ActionDraftService;
import com.campuswatch.module.confirmation.service.RiskConfirmationExecutionContext;
import com.campuswatch.module.identity.service.IdentityAuthorizationService;
import com.campuswatch.module.incident.controller.vo.ExecuteRiskDecisionRequest;
import com.campuswatch.module.incident.controller.vo.ExecuteRiskDecisionResponse;
import com.campuswatch.module.incident.controller.vo.IncidentDetailResponse;
import com.campuswatch.module.incident.controller.vo.IncidentLinkedReportVO;
import com.campuswatch.module.incident.controller.vo.IncidentListResponse;
import com.campuswatch.module.incident.controller.vo.IncidentPrimaryWarningVO;
import com.campuswatch.module.incident.controller.vo.IncidentSummaryVO;
import com.campuswatch.module.incident.controller.vo.ReportAttachmentVO;
import com.campuswatch.module.incident.controller.vo.ReportSupplementVO;
import com.campuswatch.module.incident.controller.vo.RiskDecisionVO;
import com.campuswatch.module.incident.controller.vo.UpdatePrimaryWarningRequest;
import com.campuswatch.module.incident.dal.IncidentMapper;
import com.campuswatch.module.incident.dal.ReportAttachmentMapper;
import com.campuswatch.module.incident.dal.ReportIncidentLinkMapper;
import com.campuswatch.module.incident.dal.ReportSupplementMapper;
import com.campuswatch.module.incident.dal.RiskDecisionMapper;
import com.campuswatch.module.incident.dal.dataobject.IncidentDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentSummaryRow;
import com.campuswatch.module.incident.dal.dataobject.ReportAttachmentRow;
import com.campuswatch.module.incident.dal.dataobject.ReportLinkRow;
import com.campuswatch.module.incident.dal.dataobject.ReportSupplementRow;
import com.campuswatch.module.incident.dal.dataobject.RiskDecisionDO;
import com.campuswatch.module.incident.dal.dataobject.RiskDecisionRow;
import com.campuswatch.module.notice.service.NoticeLookupService;
import com.campuswatch.module.notice.service.NoticeLookupService.AdminNoticeSnapshot;
import com.campuswatch.module.tracking.service.AuditTrailService;
import com.campuswatch.module.tracking.service.CommandReceiptRecord;
import com.campuswatch.module.tracking.service.CommandReceiptService;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Deterministic application service for incident queries, primary-warning verification, and
 * human-confirmed risk level grading/re-grading with idempotent command receipts.
 */
@Service
public class IncidentService {

    public static final String OP_DECIDE_RISK = "DECIDE_INCIDENT_RISK";

    private static final Set<String> VALID_PHASES = Set.of("ACCEPTED", "IN_PROGRESS", "CLOSED");
    private static final Set<String> VALID_RISK_FILTERS = Set.of("UNSET", "LOW", "MEDIUM", "HIGH");

    private final IncidentMapper incidentMapper;
    private final ReportIncidentLinkMapper linkMapper;
    private final ReportAttachmentMapper attachmentMapper;
    private final ReportSupplementMapper supplementMapper;
    private final RiskDecisionMapper riskDecisionMapper;
    private final ActionDraftService actionDraftService;
    private final ObjectProvider<IncidentClosureService> closureServiceProvider;
    private final NoticeLookupService noticeLookupService;
    private final IdentityAuthorizationService authorizationService;
    private final CommandReceiptService commandReceiptService;
    private final AuditTrailService auditTrailService;
    private final TransactionOperations transactionOperations;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public IncidentService(
            IncidentMapper incidentMapper,
            ReportIncidentLinkMapper linkMapper,
            ReportAttachmentMapper attachmentMapper,
            ReportSupplementMapper supplementMapper,
            RiskDecisionMapper riskDecisionMapper,
            ActionDraftService actionDraftService,
            NoticeLookupService noticeLookupService,
            IdentityAuthorizationService authorizationService,
            CommandReceiptService commandReceiptService,
            AuditTrailService auditTrailService,
            TransactionOperations transactionOperations,
            ObjectMapper objectMapper,
            Clock clock) {
        this(
                incidentMapper,
                linkMapper,
                attachmentMapper,
                supplementMapper,
                riskDecisionMapper,
                actionDraftService,
                null,
                noticeLookupService,
                authorizationService,
                commandReceiptService,
                auditTrailService,
                transactionOperations,
                objectMapper,
                clock);
    }

    @Autowired
    public IncidentService(
            IncidentMapper incidentMapper,
            ReportIncidentLinkMapper linkMapper,
            ReportAttachmentMapper attachmentMapper,
            ReportSupplementMapper supplementMapper,
            RiskDecisionMapper riskDecisionMapper,
            ActionDraftService actionDraftService,
            ObjectProvider<IncidentClosureService> closureServiceProvider,
            NoticeLookupService noticeLookupService,
            IdentityAuthorizationService authorizationService,
            CommandReceiptService commandReceiptService,
            AuditTrailService auditTrailService,
            TransactionOperations transactionOperations,
            ObjectMapper objectMapper,
            Clock clock) {
        this.incidentMapper = incidentMapper;
        this.linkMapper = linkMapper;
        this.attachmentMapper = attachmentMapper;
        this.supplementMapper = supplementMapper;
        this.riskDecisionMapper = riskDecisionMapper;
        this.actionDraftService = actionDraftService;
        this.closureServiceProvider = closureServiceProvider;
        this.noticeLookupService = noticeLookupService;
        this.authorizationService = authorizationService;
        this.commandReceiptService = commandReceiptService;
        this.auditTrailService = auditTrailService;
        this.transactionOperations = transactionOperations;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public IncidentListResponse listIncidents(
            AuthenticatedActor actor,
            UUID campusId,
            String phase,
            String riskLevel,
            int page,
            int size) {
        authorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        validatePagination(page, size, 100);
        String normalizedPhase = normalizeOptionalPhase(phase);
        String normalizedRisk = normalizeOptionalRiskFilter(riskLevel);

        Set<UUID> effectiveCampuses = resolveAdminFilterCampuses(actor, campusId);
        if (effectiveCampuses.isEmpty()) {
            return new IncidentListResponse(page, size, 0L, List.of());
        }

        int offset = (page - 1) * size;
        List<IncidentSummaryRow> rows =
                incidentMapper.selectIncidentPage(
                        effectiveCampuses, normalizedPhase, normalizedRisk, size, offset);
        long total =
                incidentMapper.countIncidentPage(
                        effectiveCampuses, normalizedPhase, normalizedRisk);

        List<IncidentSummaryVO> items =
                rows.stream().map(IncidentService::toIncidentSummary).toList();
        return new IncidentListResponse(page, size, total, items);
    }

    public IncidentDetailResponse getIncidentDetail(AuthenticatedActor actor, UUID incidentId) {
        authorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        IncidentSummaryRow row = incidentMapper.selectSummaryById(incidentId);
        if (row == null || !actor.hasCampusGrant(row.getCampusId())) {
            throw BizException.notFound("事件不存在或不在当前管理校区范围内");
        }
        return assembleIncidentDetail(row);
    }

    public IncidentDetailResponse updatePrimaryWarning(
            AuthenticatedActor actor,
            UUID incidentId,
            UpdatePrimaryWarningRequest request,
            String traceId) {
        authorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        String reason = request.reason() == null || request.reason().isBlank()
                ? null
                : request.reason().trim();

        return transactionOperations.execute(
                status -> {
                    IncidentDO incident = incidentMapper.selectByIdForUpdate(incidentId);
                    if (incident == null || !actor.hasCampusGrant(incident.getCampusId())) {
                        auditTrailService.recordAttempt(
                                traceId,
                                actor.accountId(),
                                incident == null ? null : incident.getCampusId(),
                                "UPDATE_PRIMARY_WARNING",
                                incidentId,
                                null,
                                "REJECTED",
                                ErrorCode.NOT_FOUND);
                        throw BizException.notFound("事件不存在或不在当前管理校区范围内");
                    }
                    if ("CLOSED".equals(incident.getPhase())) {
                        throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "已结案事件不可修改主预警");
                    }
                    if (!request.expectedVersion().equals(incident.getVersion())) {
                        throw BizException.conflict(
                                ErrorCode.VERSION_CONFLICT,
                                "事件版本冲突（当前版本 " + incident.getVersion() + "），请刷新后重试");
                    }

                    UUID nextWarningId = request.primaryWarningId();
                    if (nextWarningId != null) {
                        AdminNoticeSnapshot notice =
                                noticeLookupService
                                        .findVisibleNoticeForAdmin(actor, nextWarningId)
                                        .orElseThrow(
                                                () ->
                                                        BizException.notFound(
                                                                "指定的主预警不存在或不在当前管理校区范围内"));
                        if (!"WARNING".equals(notice.kind())) {
                            throw BizException.validationError("主预警必须为 WARNING 类型的预警通知");
                        }
                    }

                    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
                    UUID previousWarningId = incident.getPrimaryWarningId();
                    int updated =
                            incidentMapper.updatePrimaryWarning(
                                    incidentId, request.expectedVersion(), nextWarningId, now);
                    if (updated != 1) {
                        throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "事件并发修改冲突，请刷新后重试");
                    }

                    Map<String, Object> details = new LinkedHashMap<>();
                    details.put(
                            "previousPrimaryWarningId",
                            previousWarningId == null ? null : previousWarningId.toString());
                    details.put(
                            "nextPrimaryWarningId",
                            nextWarningId == null ? null : nextWarningId.toString());
                    if (reason != null) {
                        details.put("reason", reason);
                    }
                    auditTrailService.recordFact(
                            "INCIDENT",
                            incidentId,
                            request.expectedVersion() + 1,
                            1,
                            "INCIDENT_PRIMARY_WARNING_UPDATED",
                            incident.getCampusId(),
                            actor.accountId(),
                            now,
                            incident.getPhase(),
                            incident.getPhase(),
                            incidentId,
                            null,
                            null,
                            "ADMIN",
                            writeJson(details));

                    IncidentSummaryRow refreshed = incidentMapper.selectSummaryById(incidentId);
                    return assembleIncidentDetail(refreshed);
                });
    }

    public ExecuteRiskDecisionResponse executeRiskDecision(
            AuthenticatedActor actor,
            UUID incidentId,
            ExecuteRiskDecisionRequest request,
            String idempotencyKey,
            String traceId) {
        authorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);
        String normalizedKey = requireIdempotencyKey(idempotencyKey);
        String requestDigest =
                computeRiskExecutionDigest(
                        incidentId, request.confirmationId(), request.expectedIncidentVersion());

        try {
            return transactionOperations.execute(
                    status ->
                            executeRiskInTransaction(
                                    actor,
                                    incidentId,
                                    request,
                                    normalizedKey,
                                    requestDigest,
                                    traceId));
        } catch (DataIntegrityViolationException ex) {
            return handleConcurrentRiskConflict(
                    actor, incidentId, request, normalizedKey, requestDigest, traceId);
        }
    }

    private ExecuteRiskDecisionResponse executeRiskInTransaction(
            AuthenticatedActor actor,
            UUID incidentId,
            ExecuteRiskDecisionRequest request,
            String idempotencyKey,
            String requestDigest,
            String traceId) {
        // Fixed lock ordering per phase-2.md: lock target incident first, then confirmation row
        IncidentDO incident = incidentMapper.selectByIdForUpdate(incidentId);
        Optional<RiskConfirmationExecutionContext> confOpt =
                actionDraftService.lockRiskConfirmationForExecution(request.confirmationId());

        Optional<CommandReceiptRecord> existingByKey =
                commandReceiptService.findByActorOperationAndKey(
                        actor.accountId(), OP_DECIDE_RISK, idempotencyKey);
        if (existingByKey.isPresent()) {
            CommandReceiptRecord receipt = existingByKey.get();
            if (!requestDigest.equals(receipt.requestDigest())) {
                auditTrailService.recordAttempt(
                        traceId,
                        actor.accountId(),
                        incident == null ? null : incident.getCampusId(),
                        OP_DECIDE_RISK,
                        incidentId,
                        request.confirmationId(),
                        "REJECTED",
                        ErrorCode.IDEMPOTENCY_CONFLICT);
                throw BizException.conflict(
                        ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的风险定级请求");
            }
            return buildRiskReplayResponse(actor, incidentId, receipt);
        }

        Optional<CommandReceiptRecord> existingByConf =
                commandReceiptService.findByConfirmationId(request.confirmationId());
        if (existingByConf.isPresent()) {
            CommandReceiptRecord receipt = existingByConf.get();
            if (receipt.actorId().equals(actor.accountId())
                    && receipt.requestDigest().equals(requestDigest)) {
                return buildRiskReplayResponse(actor, incidentId, receipt);
            }
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident == null ? null : incident.getCampusId(),
                    OP_DECIDE_RISK,
                    incidentId,
                    request.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(ErrorCode.STALE_CONFIRMATION, "该确认凭据已被使用或与当前请求不匹配");
        }

        if (incident == null) {
            throw BizException.notFound("事件不存在或不在当前管理校区范围内");
        }
        if (confOpt.isEmpty()) {
            throw BizException.notFound("确认凭据不存在");
        }

        RiskConfirmationExecutionContext conf = confOpt.get();
        if (!conf.actorId().equals(actor.accountId())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_DECIDE_RISK,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.FORBIDDEN);
            throw BizException.forbidden("不能使用其他管理员的确认凭据执行风险定级");
        }

        if (!actor.hasCampusGrant(incident.getCampusId())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_DECIDE_RISK,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.FORBIDDEN);
            throw BizException.forbidden("当前管理员已不再具备该事件管辖校区的管理授权");
        }

        if (!ActionDraftService.ACTION_SET_RISK_LEVEL.equals(conf.actionType())
                || !conf.targetRef().equals(incidentId)) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_DECIDE_RISK,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(ErrorCode.STALE_CONFIRMATION, "确认凭据与目标事件或动作类型不匹配");
        }

        if (conf.confirmedRevisionNo() != conf.currentDraftRevisionNo()
                || ActionDraftService.STATUS_DISMISSED.equals(conf.draftStatus())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_DECIDE_RISK,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(ErrorCode.STALE_CONFIRMATION, "定级草案已被修订或驳回，请重新核对并确认");
        }

        if ("CLOSED".equals(incident.getPhase())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_DECIDE_RISK,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "事件已结案，不可再执行风险定级或调级");
        }

        if (conf.expectedTargetVersion() != request.expectedIncidentVersion()) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_DECIDE_RISK,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "提交的事件版本与已确认版本不一致");
        }

        if (!incident.getVersion().equals(request.expectedIncidentVersion())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    incident.getCampusId(),
                    OP_DECIDE_RISK,
                    incidentId,
                    conf.confirmationId(),
                    "REJECTED",
                    ErrorCode.STALE_CONFIRMATION);
            throw BizException.conflict(
                    ErrorCode.STALE_CONFIRMATION,
                    "确认后事件状态或版本已发生变化（当前版本 " + incident.getVersion() + "），请刷新事件详情并重新核对确认");
        }

        RiskDecisionDraftPayloadVO payload = conf.reviewedSnapshot().payload();
        String previousRisk = incident.getCurrentRisk();
        String newRisk = payload.newRisk();
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        UUID decisionId = UUID.randomUUID();

        RiskDecisionDO decision = new RiskDecisionDO();
        decision.setId(decisionId);
        decision.setIncidentId(incidentId);
        decision.setPreviousRisk(previousRisk);
        decision.setNewRisk(newRisk);
        decision.setFacts(payload.facts());
        decision.setBasisRefs(writeJson(payload.basisRefs() == null ? List.of() : payload.basisRefs()));
        decision.setReason(payload.reason());
        decision.setConfirmationId(conf.confirmationId());
        decision.setDecidedBy(actor.accountId());
        decision.setDecidedAt(now);
        riskDecisionMapper.insertDecision(decision);

        int updated =
                incidentMapper.updateCurrentRisk(
                        incidentId, incident.getVersion(), newRisk, now);
        if (updated != 1) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "事件并发定级冲突，请刷新后重试");
        }

        Map<String, Object> factDetails = new LinkedHashMap<>();
        factDetails.put("decisionId", decisionId.toString());
        factDetails.put("previousRisk", previousRisk);
        factDetails.put("newRisk", newRisk);
        factDetails.put("reason", payload.reason());
        factDetails.put("basisRefCount", payload.basisRefs() == null ? 0 : payload.basisRefs().size());
        auditTrailService.recordFact(
                "INCIDENT",
                incidentId,
                incident.getVersion() + 1,
                1,
                previousRisk == null ? "RISK_DECIDED" : "RISK_ADJUSTED",
                incident.getCampusId(),
                actor.accountId(),
                now,
                previousRisk,
                newRisk,
                incidentId,
                null,
                conf.confirmationId(),
                "ADMIN",
                writeJson(factDetails));

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("incidentId", incidentId.toString());
        summary.put("decisionId", decisionId.toString());
        summary.put("previousRisk", previousRisk);
        summary.put("newRisk", newRisk);
        CommandReceiptRecord receipt =
                commandReceiptService.recordReceipt(
                        actor.accountId(),
                        OP_DECIDE_RISK,
                        idempotencyKey,
                        requestDigest,
                        conf.confirmationId(),
                        decisionId,
                        writeJson(summary),
                        now);

        actionDraftService.markDraftExecuted(conf.draftId(), now);

        RiskDecisionVO decisionVo =
                new RiskDecisionVO(
                        decisionId,
                        incidentId,
                        previousRisk,
                        newRisk,
                        payload.facts(),
                        payload.basisRefs() == null ? List.of() : payload.basisRefs(),
                        payload.reason(),
                        conf.confirmationId(),
                        actor.accountId(),
                        actor.displayName(),
                        formatUtc(now));
        IncidentSummaryVO incidentVo =
                toIncidentSummary(incidentMapper.selectSummaryById(incidentId));
        return new ExecuteRiskDecisionResponse(false, receipt.receiptId(), decisionVo, incidentVo);
    }

    private ExecuteRiskDecisionResponse handleConcurrentRiskConflict(
            AuthenticatedActor actor,
            UUID incidentId,
            ExecuteRiskDecisionRequest request,
            String idempotencyKey,
            String requestDigest,
            String traceId) {
        Optional<CommandReceiptRecord> byKey =
                commandReceiptService.findByActorOperationAndKey(
                        actor.accountId(), OP_DECIDE_RISK, idempotencyKey);
        if (byKey.isPresent()) {
            CommandReceiptRecord receipt = byKey.get();
            if (!requestDigest.equals(receipt.requestDigest())) {
                auditTrailService.recordAttempt(
                        traceId,
                        actor.accountId(),
                        null,
                        OP_DECIDE_RISK,
                        incidentId,
                        request.confirmationId(),
                        "REJECTED",
                        ErrorCode.IDEMPOTENCY_CONFLICT);
                throw BizException.conflict(
                        ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的风险定级请求");
            }
            return buildRiskReplayResponse(actor, incidentId, receipt);
        }
        Optional<CommandReceiptRecord> byConf =
                commandReceiptService.findByConfirmationId(request.confirmationId());
        if (byConf.isPresent()) {
            CommandReceiptRecord receipt = byConf.get();
            if (receipt.actorId().equals(actor.accountId())
                    && receipt.requestDigest().equals(requestDigest)) {
                return buildRiskReplayResponse(actor, incidentId, receipt);
            }
            throw BizException.conflict(ErrorCode.STALE_CONFIRMATION, "该确认凭据已被使用或与当前请求不匹配");
        }
        throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "并发风险定级冲突，请查询确认回执后重试");
    }

    private ExecuteRiskDecisionResponse buildRiskReplayResponse(
            AuthenticatedActor actor, UUID incidentId, CommandReceiptRecord receipt) {
        IncidentSummaryRow incRow = incidentMapper.selectSummaryById(incidentId);
        if (incRow == null || !actor.hasCampusGrant(incRow.getCampusId())) {
            throw BizException.forbidden("当前管理员无权查看该事件的定级回执");
        }
        RiskDecisionRow decRow = riskDecisionMapper.selectRowById(receipt.resultRef());
        if (decRow == null) {
            throw new IllegalStateException(
                    "Committed risk decision not found for receipt " + receipt.receiptId());
        }
        return new ExecuteRiskDecisionResponse(
                true, receipt.receiptId(), toRiskDecisionVo(decRow), toIncidentSummary(incRow));
    }

    private IncidentDetailResponse assembleIncidentDetail(IncidentSummaryRow row) {
        List<ReportLinkRow> linkRows = linkMapper.selectActiveByIncidentId(row.getIncidentId());
        List<UUID> reportIds = linkRows.stream().map(ReportLinkRow::getReportId).toList();

        Map<UUID, List<ReportAttachmentRow>> attachmentsByReport =
                reportIds.isEmpty()
                        ? Map.of()
                        : attachmentMapper.selectByReportIds(reportIds).stream()
                                .collect(
                                        Collectors.groupingBy(
                                                ReportAttachmentRow::getReportId,
                                                LinkedHashMap::new,
                                                Collectors.toList()));
        Map<UUID, List<ReportSupplementRow>> supplementsByReport =
                reportIds.isEmpty()
                        ? Map.of()
                        : supplementMapper.selectByReportIds(reportIds).stream()
                                .collect(
                                        Collectors.groupingBy(
                                                ReportSupplementRow::getReportId,
                                                LinkedHashMap::new,
                                                Collectors.toList()));

        List<IncidentLinkedReportVO> linkedReports =
                linkRows.stream()
                        .map(
                                lr -> {
                                    List<ReportAttachmentRow> rAtts =
                                            attachmentsByReport.getOrDefault(
                                                    lr.getReportId(), List.of());
                                    List<ReportAttachmentVO> initialAtts =
                                            rAtts.stream()
                                                    .filter(a -> a.getSupplementId() == null)
                                                    .map(ReportService::toAttachmentVo)
                                                    .toList();
                                    Map<UUID, List<ReportAttachmentVO>> attBySup =
                                            rAtts.stream()
                                                    .filter(a -> a.getSupplementId() != null)
                                                    .collect(
                                                            Collectors.groupingBy(
                                                                    ReportAttachmentRow::getSupplementId,
                                                                    LinkedHashMap::new,
                                                                    Collectors.mapping(
                                                                            ReportService::toAttachmentVo,
                                                                            Collectors.toList())));
                                    List<ReportSupplementVO> supVos =
                                            supplementsByReport
                                                    .getOrDefault(lr.getReportId(), List.of())
                                                    .stream()
                                                    .map(
                                                            s ->
                                                                    new ReportSupplementVO(
                                                                            s.getSupplementId(),
                                                                            s.getAuthorId(),
                                                                            s.getAuthorName(),
                                                                            s.getContent(),
                                                                            formatUtc(
                                                                                    s.getCreatedAt()),
                                                                            attBySup.getOrDefault(
                                                                                    s.getSupplementId(),
                                                                                    List.of())))
                                                    .toList();

                                    return new IncidentLinkedReportVO(
                                            lr.getLinkId(),
                                            lr.getReportId(),
                                            lr.getReporterId(),
                                            lr.getReporterName(),
                                            lr.getLocation(),
                                            lr.getDescription(),
                                            formatNullableUtc(lr.getObservedAt()),
                                            formatUtc(lr.getSubmittedAt()),
                                            lr.getSourceDeliveryId(),
                                            lr.getSourceNoticeId(),
                                            lr.getSourceNoticeTitle(),
                                            formatUtc(lr.getLinkedAt()),
                                            lr.getLinkReason(),
                                            initialAtts,
                                            supVos);
                                })
                        .toList();

        List<RiskDecisionVO> riskDecisions =
                riskDecisionMapper.selectByIncidentId(row.getIncidentId()).stream()
                        .map(this::toRiskDecisionVo)
                        .toList();

        IncidentPrimaryWarningVO primaryWarning =
                row.getPrimaryWarningId() == null
                        ? null
                        : new IncidentPrimaryWarningVO(
                                row.getPrimaryWarningId(),
                                row.getPrimaryWarningKind(),
                                row.getPrimaryWarningTitle(),
                                formatNullableUtc(row.getPrimaryWarningFirstPublishedAt()));

        IncidentClosureService closureService =
                closureServiceProvider == null ? null : closureServiceProvider.getIfAvailable();
        IncidentClosureService.IncidentClosureEnrichment enrichment =
                closureService == null
                        ? new IncidentClosureService.IncidentClosureEnrichment(
                                List.of(), List.of(), null, null)
                        : closureService.buildEnrichment(row.getIncidentId());

        return new IncidentDetailResponse(
                row.getIncidentId(),
                row.getCampusId(),
                row.getCampusCode(),
                row.getCampusName(),
                row.getLocationSummary(),
                row.getPhase(),
                row.getCurrentRisk(),
                primaryWarning,
                formatUtc(row.getAcceptedAt()),
                row.getAcceptedBy(),
                row.getAcceptedByName(),
                row.getIntakeReportId(),
                formatNullableUtc(row.getFirstReportedAt()),
                row.getPredecessorId(),
                row.getRelationKind(),
                row.getVersion() == null ? 1L : row.getVersion(),
                linkedReports,
                riskDecisions,
                enrichment.requirements(),
                enrichment.tasks(),
                enrichment.closure(),
                enrichment.closureReadiness());
    }

    static IncidentSummaryVO toIncidentSummary(IncidentSummaryRow row) {
        return new IncidentSummaryVO(
                row.getIncidentId(),
                row.getCampusId(),
                row.getCampusCode(),
                row.getCampusName(),
                row.getLocationSummary(),
                row.getPhase(),
                row.getCurrentRisk(),
                row.getPrimaryWarningId(),
                row.getPrimaryWarningTitle(),
                formatUtc(row.getAcceptedAt()),
                row.getAcceptedBy(),
                row.getAcceptedByName(),
                row.getIntakeReportId(),
                formatNullableUtc(row.getFirstReportedAt()),
                safeLong(row.getReportCount()),
                safeLong(row.getRiskDecisionCount()),
                row.getVersion() == null ? 1L : row.getVersion());
    }

    private RiskDecisionVO toRiskDecisionVo(RiskDecisionRow row) {
        return new RiskDecisionVO(
                row.getDecisionId(),
                row.getIncidentId(),
                row.getPreviousRisk(),
                row.getNewRisk(),
                row.getFacts(),
                readBasisRefs(row.getBasisRefs()),
                row.getReason(),
                row.getConfirmationId(),
                row.getDecidedBy(),
                row.getDecidedByName(),
                formatUtc(row.getDecidedAt()));
    }

    private Set<UUID> resolveAdminFilterCampuses(AuthenticatedActor actor, UUID requestedCampusId) {
        if (requestedCampusId != null) {
            authorizationService.requireAdminCampusGrant(actor, requestedCampusId);
            return Set.of(requestedCampusId);
        }
        return actor.authorizedCampusIds();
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

    private static String normalizeOptionalPhase(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if (!VALID_PHASES.contains(normalized)) {
            throw BizException.validationError("phase 仅支持 ACCEPTED、IN_PROGRESS 或 CLOSED");
        }
        return normalized;
    }

    private static String normalizeOptionalRiskFilter(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if (!VALID_RISK_FILTERS.contains(normalized)) {
            throw BizException.validationError("riskLevel 仅支持 UNSET、LOW、MEDIUM 或 HIGH");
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

    private static String computeRiskExecutionDigest(
            UUID incidentId, UUID confirmationId, long expectedIncidentVersion) {
        return TokenDigester.sha256Hex(
                "DECIDE_RISK:v1|"
                        + incidentId
                        + "|"
                        + confirmationId
                        + "|"
                        + expectedIncidentVersion);
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize JSON", ex);
        }
    }

    private List<RiskBasisRefVO> readBasisRefs(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<RiskBasisRefVO>>() {});
        } catch (Exception ex) {
            return List.of();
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
