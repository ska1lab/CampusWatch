package com.campuswatch.module.incident.service;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.common.security.TokenDigester;
import com.campuswatch.module.file.service.FileAssetService;
import com.campuswatch.module.file.service.FileAssetSnapshot;
import com.campuswatch.module.file.service.FilePurpose;
import com.campuswatch.module.identity.service.CampusDirectoryService;
import com.campuswatch.module.identity.service.CampusSnapshot;
import com.campuswatch.module.identity.service.IdentityAuthorizationService;
import com.campuswatch.module.incident.controller.vo.CreateReportRequest;
import com.campuswatch.module.incident.controller.vo.CreateReportSupplementRequest;
import com.campuswatch.module.incident.controller.vo.IncidentSummaryVO;
import com.campuswatch.module.incident.controller.vo.ReportAttachmentVO;
import com.campuswatch.module.incident.controller.vo.ReportCurrentLinkVO;
import com.campuswatch.module.incident.controller.vo.ReportDetailResponse;
import com.campuswatch.module.incident.controller.vo.ReportListItemVO;
import com.campuswatch.module.incident.controller.vo.ReportListResponse;
import com.campuswatch.module.incident.controller.vo.ReportProgressIncidentVO;
import com.campuswatch.module.incident.controller.vo.ReportProgressResponse;
import com.campuswatch.module.incident.controller.vo.ReportSourceDeliveryVO;
import com.campuswatch.module.incident.controller.vo.ReportSupplementVO;
import com.campuswatch.module.incident.controller.vo.ReviewReportRequest;
import com.campuswatch.module.incident.controller.vo.ReviewReportResponse;
import com.campuswatch.module.incident.dal.IncidentMapper;
import com.campuswatch.module.incident.dal.IncidentReportMapper;
import com.campuswatch.module.incident.dal.ReportAttachmentMapper;
import com.campuswatch.module.incident.dal.ReportIncidentLinkMapper;
import com.campuswatch.module.incident.dal.ReportSupplementMapper;
import com.campuswatch.module.incident.dal.dataobject.IncidentDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentReportDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentSummaryRow;
import com.campuswatch.module.incident.dal.dataobject.ReportAttachmentDO;
import com.campuswatch.module.incident.dal.dataobject.ReportAttachmentRow;
import com.campuswatch.module.incident.dal.dataobject.ReportIncidentLinkDO;
import com.campuswatch.module.incident.dal.dataobject.ReportSummaryRow;
import com.campuswatch.module.incident.dal.dataobject.ReportSupplementDO;
import com.campuswatch.module.incident.dal.dataobject.ReportSupplementRow;
import com.campuswatch.module.notice.service.NoticeLookupService;
import com.campuswatch.module.notice.service.NoticeLookupService.AdminNoticeSnapshot;
import com.campuswatch.module.notice.service.NoticeLookupService.ReceivedDeliverySnapshot;
import com.campuswatch.module.tracking.service.AuditTrailService;
import com.campuswatch.module.tracking.service.CommandReceiptRecord;
import com.campuswatch.module.tracking.service.CommandReceiptService;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Application service for incident report submission, reporter supplements, isolated personal
 * progress summaries, and admin review / intake / merge into incidents.
 */
@Service
public class ReportService {

    public static final String STATUS_PENDING_REVIEW = "PENDING_REVIEW";
    public static final String STATUS_NEEDS_INFO = "NEEDS_INFO";
    public static final String STATUS_ACCEPTED = "ACCEPTED";
    public static final String STATUS_DECLINED = "DECLINED";

    public static final String DECISION_REQUEST_INFO = "REQUEST_INFO";
    public static final String DECISION_DECLINE = "DECLINE";
    public static final String DECISION_ACCEPT_NEW = "ACCEPT_NEW_INCIDENT";
    public static final String DECISION_MERGE = "MERGE_INTO_INCIDENT";

    public static final String PHASE_ACCEPTED = "ACCEPTED";

    private static final String OP_CREATE_REPORT = "CREATE_REPORT";
    private static final String OP_ADD_SUPPLEMENT = "ADD_REPORT_SUPPLEMENT";
    private static final String OP_REVIEW_REPORT = "REVIEW_REPORT";

    private static final Set<String> VALID_REVIEW_STATUSES =
            Set.of(STATUS_PENDING_REVIEW, STATUS_NEEDS_INFO, STATUS_ACCEPTED, STATUS_DECLINED);
    private static final Set<String> VALID_DECISIONS =
            Set.of(DECISION_REQUEST_INFO, DECISION_DECLINE, DECISION_ACCEPT_NEW, DECISION_MERGE);

    private final IncidentReportMapper reportMapper;
    private final ReportSupplementMapper supplementMapper;
    private final ReportAttachmentMapper attachmentMapper;
    private final IncidentMapper incidentMapper;
    private final ReportIncidentLinkMapper linkMapper;
    private final CampusDirectoryService campusDirectoryService;
    private final IdentityAuthorizationService authorizationService;
    private final FileAssetService fileAssetService;
    private final NoticeLookupService noticeLookupService;
    private final CommandReceiptService commandReceiptService;
    private final AuditTrailService auditTrailService;
    private final TransactionOperations transactionOperations;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public ReportService(
            IncidentReportMapper reportMapper,
            ReportSupplementMapper supplementMapper,
            ReportAttachmentMapper attachmentMapper,
            IncidentMapper incidentMapper,
            ReportIncidentLinkMapper linkMapper,
            CampusDirectoryService campusDirectoryService,
            IdentityAuthorizationService authorizationService,
            FileAssetService fileAssetService,
            NoticeLookupService noticeLookupService,
            CommandReceiptService commandReceiptService,
            AuditTrailService auditTrailService,
            TransactionOperations transactionOperations,
            ObjectMapper objectMapper,
            Clock clock) {
        this.reportMapper = reportMapper;
        this.supplementMapper = supplementMapper;
        this.attachmentMapper = attachmentMapper;
        this.incidentMapper = incidentMapper;
        this.linkMapper = linkMapper;
        this.campusDirectoryService = campusDirectoryService;
        this.authorizationService = authorizationService;
        this.fileAssetService = fileAssetService;
        this.noticeLookupService = noticeLookupService;
        this.commandReceiptService = commandReceiptService;
        this.auditTrailService = auditTrailService;
        this.transactionOperations = transactionOperations;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public record ReportWriteResult(ReportDetailResponse response, boolean replayed) {}

    public ReportWriteResult createReport(
            AuthenticatedActor actor,
            CreateReportRequest request,
            String idempotencyKey,
            String traceId) {
        authorizationService.requireRole(actor, ActorRole.STUDENT_STAFF);

        UUID occurredCampusId = request.occurredCampusId();
        if (occurredCampusId == null) {
            throw BizException.validationError("发生校区 occurredCampusId 不能为空");
        }
        List<CampusSnapshot> campuses =
                campusDirectoryService.findSnapshotsByIds(Set.of(occurredCampusId));
        if (campuses.isEmpty()) {
            throw BizException.validationError("所选发生校区不存在");
        }

        String location = trimRequired(request.location(), 200, "可定位地点 location 不能为空");
        String description = trimRequired(request.description(), 4000, "现场描述 description 不能为空");
        Instant observedAt =
                request.observedAt() == null
                        ? null
                        : request.observedAt().truncatedTo(ChronoUnit.MICROS);
        UUID sourceDeliveryId = request.sourceDeliveryId();
        if (sourceDeliveryId != null) {
            Optional<ReceivedDeliverySnapshot> deliveryOpt =
                    noticeLookupService.findReceivedDelivery(sourceDeliveryId, actor.accountId());
            if (deliveryOpt.isEmpty()) {
                throw BizException.notFound("来源预警投递不存在或不属于当前账号收件记录");
            }
        }
        List<UUID> attachmentIds = normalizeAndValidateAttachments(actor, request.attachmentIds());

        String normalizedKey = normalizeOptionalKey(idempotencyKey);
        String requestDigest =
                computeCreateReportDigest(
                        occurredCampusId,
                        location,
                        description,
                        observedAt,
                        sourceDeliveryId,
                        attachmentIds);

        try {
            return transactionOperations.execute(
                    status ->
                            executeCreateReport(
                                    actor,
                                    occurredCampusId,
                                    location,
                                    description,
                                    observedAt,
                                    sourceDeliveryId,
                                    attachmentIds,
                                    normalizedKey,
                                    requestDigest,
                                    traceId));
        } catch (DataIntegrityViolationException ex) {
            if (normalizedKey != null) {
                Optional<CommandReceiptRecord> existing =
                        commandReceiptService.findByActorOperationAndKey(
                                actor.accountId(), OP_CREATE_REPORT, normalizedKey);
                if (existing.isPresent()) {
                    if (!requestDigest.equals(existing.get().requestDigest())) {
                        throw BizException.conflict(
                                ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的上报内容");
                    }
                    return new ReportWriteResult(
                            getReportDetail(actor, existing.get().resultRef()), true);
                }
            }
            throw ex;
        }
    }

    private ReportWriteResult executeCreateReport(
            AuthenticatedActor actor,
            UUID occurredCampusId,
            String location,
            String description,
            Instant observedAt,
            UUID sourceDeliveryId,
            List<UUID> attachmentIds,
            String normalizedKey,
            String requestDigest,
            String traceId) {
        if (normalizedKey != null) {
            Optional<CommandReceiptRecord> existing =
                    commandReceiptService.findByActorOperationAndKey(
                            actor.accountId(), OP_CREATE_REPORT, normalizedKey);
            if (existing.isPresent()) {
                CommandReceiptRecord receipt = existing.get();
                if (!requestDigest.equals(receipt.requestDigest())) {
                    auditTrailService.recordAttempt(
                            traceId,
                            actor.accountId(),
                            occurredCampusId,
                            OP_CREATE_REPORT,
                            receipt.resultRef(),
                            null,
                            "REJECTED",
                            ErrorCode.IDEMPOTENCY_CONFLICT);
                    throw BizException.conflict(
                            ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的上报内容");
                }
                return new ReportWriteResult(getReportDetail(actor, receipt.resultRef()), true);
            }
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        UUID reportId = UUID.randomUUID();

        IncidentReportDO report = new IncidentReportDO();
        report.setId(reportId);
        report.setReporterId(actor.accountId());
        report.setOccurredCampusId(occurredCampusId);
        report.setLocation(location);
        report.setDescription(description);
        report.setObservedAt(observedAt);
        report.setSubmittedAt(now);
        report.setSourceDeliveryId(sourceDeliveryId);
        report.setReviewStatus(STATUS_PENDING_REVIEW);
        report.setReviewReason(null);
        report.setReviewedBy(null);
        report.setReviewedAt(null);
        report.setVersion(1L);
        report.setUpdatedAt(now);
        reportMapper.insertReport(report);

        for (UUID assetId : attachmentIds) {
            ReportAttachmentDO att = new ReportAttachmentDO();
            att.setId(UUID.randomUUID());
            att.setReportId(reportId);
            att.setSupplementId(null);
            att.setAssetId(assetId);
            att.setCreatedAt(now);
            attachmentMapper.insertAttachmentIgnoreDuplicate(att);
        }

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("reportId", reportId.toString());
        details.put("location", location);
        details.put("attachmentCount", attachmentIds.size());
        if (sourceDeliveryId != null) {
            details.put("sourceDeliveryId", sourceDeliveryId.toString());
        }
        auditTrailService.recordFact(
                "INCIDENT",
                reportId,
                1L,
                1,
                "REPORT_SUBMITTED",
                occurredCampusId,
                actor.accountId(),
                now,
                null,
                STATUS_PENDING_REVIEW,
                null,
                null,
                null,
                "REPORTER",
                writeJson(details));

        if (normalizedKey != null) {
            commandReceiptService.recordReceipt(
                    actor.accountId(),
                    OP_CREATE_REPORT,
                    normalizedKey,
                    requestDigest,
                    null,
                    reportId,
                    writeJson(Map.of("reportId", reportId.toString())),
                    now);
        }

        return new ReportWriteResult(loadReportDetail(reportId), false);
    }

    public ReportListResponse listReports(
            AuthenticatedActor actor,
            UUID campusId,
            String reviewStatus,
            UUID incidentId,
            int page,
            int size) {
        authorizationService.requireRole(actor, ActorRole.STUDENT_STAFF, ActorRole.DUTY_ADMIN);
        validatePagination(page, size, 100);
        String normalizedStatus = normalizeOptionalReviewStatus(reviewStatus);

        UUID reporterIdFilter = null;
        Collection<UUID> campusFilter = null;
        UUID incidentFilter = null;

        if (actor.isStudentStaff()) {
            reporterIdFilter = actor.accountId();
            if (campusId != null) {
                campusFilter = Set.of(campusId);
            }
        } else {
            Set<UUID> effectiveCampuses = resolveAdminFilterCampuses(actor, campusId);
            if (effectiveCampuses.isEmpty()) {
                return new ReportListResponse(page, size, 0L, List.of());
            }
            campusFilter = effectiveCampuses;
            incidentFilter = incidentId;
        }

        int offset = (page - 1) * size;
        List<ReportSummaryRow> rows =
                reportMapper.selectReportPage(
                        reporterIdFilter, campusFilter, normalizedStatus, incidentFilter, size, offset);
        long total =
                reportMapper.countReportPage(
                        reporterIdFilter, campusFilter, normalizedStatus, incidentFilter);

        List<ReportListItemVO> items = rows.stream().map(ReportService::toListItem).toList();
        return new ReportListResponse(page, size, total, items);
    }

    public ReportDetailResponse getReportDetail(AuthenticatedActor actor, UUID reportId) {
        authorizationService.requireRole(actor, ActorRole.STUDENT_STAFF, ActorRole.DUTY_ADMIN);
        ReportSummaryRow row = reportMapper.selectSummaryById(reportId);
        if (row == null) {
            throw BizException.notFound("上报记录不存在");
        }
        if (actor.isStudentStaff()) {
            if (!actor.accountId().equals(row.getReporterId())) {
                throw BizException.notFound("上报记录不存在或无权查看");
            }
        } else if (!actor.hasCampusGrant(row.getOccurredCampusId())
                && (row.getCurrentIncidentCampusId() == null
                        || !actor.hasCampusGrant(row.getCurrentIncidentCampusId()))) {
            throw BizException.notFound("上报记录不存在或不在当前管理校区范围内");
        }
        return assembleReportDetail(row);
    }

    public ReportWriteResult addSupplement(
            AuthenticatedActor actor,
            UUID reportId,
            CreateReportSupplementRequest request,
            String idempotencyKey,
            String traceId) {
        authorizationService.requireRole(actor, ActorRole.STUDENT_STAFF);

        String content = request.content() == null ? "" : request.content().trim();
        if (content.length() > 4000) {
            throw BizException.validationError("补充说明长度不能超过 4000 字符");
        }
        List<UUID> attachmentIds = normalizeAndValidateAttachments(actor, request.attachmentIds());
        if (content.isEmpty() && attachmentIds.isEmpty()) {
            throw BizException.validationError("补充说明 content 与附件 attachmentIds 至少填写一项");
        }

        String normalizedKey = normalizeOptionalKey(idempotencyKey);
        String requestDigest = computeSupplementDigest(reportId, content, attachmentIds);

        return transactionOperations.execute(
                status ->
                        executeAddSupplement(
                                actor,
                                reportId,
                                content,
                                attachmentIds,
                                normalizedKey,
                                requestDigest,
                                traceId));
    }

    private ReportWriteResult executeAddSupplement(
            AuthenticatedActor actor,
            UUID reportId,
            String content,
            List<UUID> attachmentIds,
            String normalizedKey,
            String requestDigest,
            String traceId) {
        if (normalizedKey != null) {
            Optional<CommandReceiptRecord> existing =
                    commandReceiptService.findByActorOperationAndKey(
                            actor.accountId(), OP_ADD_SUPPLEMENT, normalizedKey);
            if (existing.isPresent()) {
                CommandReceiptRecord receipt = existing.get();
                if (!requestDigest.equals(receipt.requestDigest())) {
                    auditTrailService.recordAttempt(
                            traceId,
                            actor.accountId(),
                            null,
                            OP_ADD_SUPPLEMENT,
                            reportId,
                            null,
                            "REJECTED",
                            ErrorCode.IDEMPOTENCY_CONFLICT);
                    throw BizException.conflict(
                            ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的补充内容");
                }
                return new ReportWriteResult(getReportDetail(actor, reportId), true);
            }
        }

        IncidentReportDO report = reportMapper.selectByIdForUpdate(reportId);
        if (report == null || !actor.accountId().equals(report.getReporterId())) {
            throw BizException.notFound("上报记录不存在或无权补充");
        }
        if (STATUS_DECLINED.equals(report.getReviewStatus())) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "已不予受理的上报不能继续补充");
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        UUID supplementId = UUID.randomUUID();
        ReportSupplementDO supplement = new ReportSupplementDO();
        supplement.setId(supplementId);
        supplement.setReportId(reportId);
        supplement.setAuthorId(actor.accountId());
        supplement.setContent(content);
        supplement.setCreatedAt(now);
        supplementMapper.insertSupplement(supplement);

        for (UUID assetId : attachmentIds) {
            ReportAttachmentDO att = new ReportAttachmentDO();
            att.setId(UUID.randomUUID());
            att.setReportId(reportId);
            att.setSupplementId(supplementId);
            att.setAssetId(assetId);
            att.setCreatedAt(now);
            attachmentMapper.insertAttachmentIgnoreDuplicate(att);
        }

        String fromStatus = report.getReviewStatus();
        String nextStatus =
                STATUS_NEEDS_INFO.equals(fromStatus) ? STATUS_PENDING_REVIEW : fromStatus;
        long expectedVersion = report.getVersion();
        int updated =
                reportMapper.advanceAfterSupplement(reportId, expectedVersion, nextStatus, now);
        if (updated != 1) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "上报记录并发更新冲突，请刷新后重试");
        }

        ReportIncidentLinkDO activeLink = linkMapper.selectActiveByReportId(reportId);
        UUID linkedIncidentId = activeLink == null ? null : activeLink.getIncidentId();

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("reportId", reportId.toString());
        details.put("supplementId", supplementId.toString());
        details.put("attachmentCount", attachmentIds.size());
        auditTrailService.recordFact(
                "INCIDENT",
                reportId,
                expectedVersion + 1,
                1,
                "REPORT_SUPPLEMENTED",
                report.getOccurredCampusId(),
                actor.accountId(),
                now,
                fromStatus,
                nextStatus,
                linkedIncidentId,
                null,
                null,
                "REPORTER",
                writeJson(details));

        if (normalizedKey != null) {
            commandReceiptService.recordReceipt(
                    actor.accountId(),
                    OP_ADD_SUPPLEMENT,
                    normalizedKey,
                    requestDigest,
                    null,
                    supplementId,
                    writeJson(Map.of("reportId", reportId.toString(), "supplementId", supplementId.toString())),
                    now);
        }

        return new ReportWriteResult(loadReportDetail(reportId), false);
    }

    public ReportProgressResponse getReportProgress(AuthenticatedActor actor, UUID reportId) {
        authorizationService.requireRole(actor, ActorRole.STUDENT_STAFF);
        ReportSummaryRow row = reportMapper.selectSummaryById(reportId);
        if (row == null || !actor.accountId().equals(row.getReporterId())) {
            throw BizException.notFound("上报记录不存在或无权查看");
        }

        ReportProgressIncidentVO linkedIncident = null;
        if (row.getCurrentIncidentId() != null) {
            linkedIncident =
                    new ReportProgressIncidentVO(
                            row.getCurrentIncidentId(),
                            row.getCurrentIncidentCampusId(),
                            row.getCurrentIncidentCampusName(),
                            row.getCurrentIncidentPhase(),
                            row.getCurrentIncidentRisk(),
                            row.getCurrentIncidentRisk() != null,
                            formatNullableUtc(row.getCurrentIncidentAcceptedAt()),
                            row.getCurrentIncidentPrimaryWarningTitle());
        }

        return new ReportProgressResponse(
                row.getReportId(),
                row.getOccurredCampusId(),
                row.getOccurredCampusName(),
                row.getLocation(),
                formatUtc(row.getSubmittedAt()),
                row.getReviewStatus(),
                row.getReviewReason(),
                formatNullableUtc(row.getReviewedAt()),
                safeLong(row.getSupplementCount()),
                safeLong(row.getAttachmentCount()),
                buildPersonalStatusSummary(row),
                linkedIncident);
    }

    public ReviewReportResponse reviewReport(
            AuthenticatedActor actor,
            UUID reportId,
            ReviewReportRequest request,
            String idempotencyKey,
            String traceId) {
        authorizationService.requireRole(actor, ActorRole.DUTY_ADMIN);

        String decision = normalizeDecision(request.decision());
        String reason = trimToNull(request.reason());
        if ((DECISION_REQUEST_INFO.equals(decision) || DECISION_DECLINE.equals(decision))
                && reason == null) {
            throw BizException.validationError("要求补充或不予受理时必须填写审核理由 reason");
        }
        if (DECISION_MERGE.equals(decision) && request.targetIncidentId() == null) {
            throw BizException.validationError("归入已有事件时必须指定 targetIncidentId");
        }

        String normalizedKey = normalizeOptionalKey(idempotencyKey);
        String requestDigest = computeReviewDigest(reportId, decision, request, reason);

        try {
            return transactionOperations.execute(
                    status ->
                            executeReviewReport(
                                    actor,
                                    reportId,
                                    decision,
                                    request,
                                    reason,
                                    normalizedKey,
                                    requestDigest,
                                    traceId));
        } catch (DataIntegrityViolationException ex) {
            if (normalizedKey != null) {
                Optional<CommandReceiptRecord> existing =
                        commandReceiptService.findByActorOperationAndKey(
                                actor.accountId(), OP_REVIEW_REPORT, normalizedKey);
                if (existing.isPresent()) {
                    if (!requestDigest.equals(existing.get().requestDigest())) {
                        throw BizException.conflict(
                                ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的审核请求");
                    }
                    return buildReviewReplayResponse(actor, reportId, existing.get());
                }
            }
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "该上报已被并发受理，请刷新后查看最新状态");
        }
    }

    private ReviewReportResponse executeReviewReport(
            AuthenticatedActor actor,
            UUID reportId,
            String decision,
            ReviewReportRequest request,
            String reason,
            String normalizedKey,
            String requestDigest,
            String traceId) {
        if (normalizedKey != null) {
            Optional<CommandReceiptRecord> existing =
                    commandReceiptService.findByActorOperationAndKey(
                            actor.accountId(), OP_REVIEW_REPORT, normalizedKey);
            if (existing.isPresent()) {
                CommandReceiptRecord receipt = existing.get();
                if (!requestDigest.equals(receipt.requestDigest())) {
                    auditTrailService.recordAttempt(
                            traceId,
                            actor.accountId(),
                            null,
                            OP_REVIEW_REPORT,
                            reportId,
                            null,
                            "REJECTED",
                            ErrorCode.IDEMPOTENCY_CONFLICT);
                    throw BizException.conflict(
                            ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的审核请求");
                }
                return buildReviewReplayResponse(actor, reportId, receipt);
            }
        }

        IncidentReportDO report = reportMapper.selectByIdForUpdate(reportId);
        if (report == null || !actor.hasCampusGrant(report.getOccurredCampusId())) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    report == null ? null : report.getOccurredCampusId(),
                    OP_REVIEW_REPORT,
                    reportId,
                    null,
                    "REJECTED",
                    ErrorCode.NOT_FOUND);
            throw BizException.notFound("上报记录不存在或不在当前管理校区范围内");
        }

        String fromStatus = report.getReviewStatus();
        if (STATUS_ACCEPTED.equals(fromStatus) || STATUS_DECLINED.equals(fromStatus)) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    report.getOccurredCampusId(),
                    OP_REVIEW_REPORT,
                    reportId,
                    null,
                    "REJECTED",
                    ErrorCode.VERSION_CONFLICT);
            throw BizException.conflict(
                    ErrorCode.VERSION_CONFLICT, "该上报已完成受理或已不予受理，不能重复审核");
        }
        if (!request.expectedVersion().equals(report.getVersion())) {
            throw BizException.conflict(
                    ErrorCode.VERSION_CONFLICT,
                    "上报记录版本冲突（当前版本 " + report.getVersion() + "），请刷新后重试");
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        UUID affectedIncidentId = null;
        String nextStatus;
        String factKind;

        switch (decision) {
            case DECISION_REQUEST_INFO -> {
                nextStatus = STATUS_NEEDS_INFO;
                factKind = "REPORT_INFO_REQUESTED";
            }
            case DECISION_DECLINE -> {
                nextStatus = STATUS_DECLINED;
                factKind = "REPORT_DECLINED";
            }
            case DECISION_ACCEPT_NEW -> {
                nextStatus = STATUS_ACCEPTED;
                factKind = "INCIDENT_ACCEPTED";
                UUID primaryWarningId =
                        resolveInitialPrimaryWarning(
                                actor,
                                report,
                                request.primaryWarningId(),
                                Boolean.TRUE.equals(request.adoptSourceWarning()));

                UUID incidentId = UUID.randomUUID();
                IncidentDO incident = new IncidentDO();
                incident.setId(incidentId);
                incident.setCampusId(report.getOccurredCampusId());
                incident.setPhase(PHASE_ACCEPTED);
                incident.setCurrentRisk(null);
                incident.setPrimaryWarningId(primaryWarningId);
                incident.setAcceptedAt(now);
                incident.setAcceptedBy(actor.accountId());
                incident.setIntakeReportId(reportId);
                incident.setFirstReportedAt(report.getSubmittedAt());
                incident.setPredecessorId(null);
                incident.setRelationKind(null);
                incident.setVersion(1L);
                incident.setUpdatedAt(now);
                incidentMapper.insertIncident(incident);

                ReportIncidentLinkDO link = new ReportIncidentLinkDO();
                link.setId(UUID.randomUUID());
                link.setReportId(reportId);
                link.setIncidentId(incidentId);
                link.setValidFrom(now);
                link.setValidTo(null);
                link.setOperatorId(actor.accountId());
                link.setReason(reason);
                linkMapper.insertLink(link);

                affectedIncidentId = incidentId;
            }
            case DECISION_MERGE -> {
                nextStatus = STATUS_ACCEPTED;
                factKind = "REPORT_MERGED_INTO_INCIDENT";
                IncidentDO targetIncident =
                        incidentMapper.selectByIdForUpdate(request.targetIncidentId());
                if (targetIncident == null
                        || !actor.hasCampusGrant(targetIncident.getCampusId())) {
                    throw BizException.notFound("目标事件不存在或不在当前管理校区范围内");
                }
                if (!targetIncident.getCampusId().equals(report.getOccurredCampusId())) {
                    throw BizException.validationError("目标事件与上报发生校区不一致，不能跨校区归并");
                }
                if ("CLOSED".equals(targetIncident.getPhase())) {
                    throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "已结案事件不能再归入新上报");
                }

                ReportIncidentLinkDO link = new ReportIncidentLinkDO();
                link.setId(UUID.randomUUID());
                link.setReportId(reportId);
                link.setIncidentId(targetIncident.getId());
                link.setValidFrom(now);
                link.setValidTo(null);
                link.setOperatorId(actor.accountId());
                link.setReason(reason);
                linkMapper.insertLink(link);

                int bumped =
                        incidentMapper.bumpVersion(
                                targetIncident.getId(), targetIncident.getVersion(), now);
                if (bumped != 1) {
                    throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "目标事件并发冲突，请刷新后重试");
                }

                affectedIncidentId = targetIncident.getId();
            }
            default -> throw BizException.validationError("不支持的审核决定: " + decision);
        }

        int updated =
                reportMapper.updateReview(
                        reportId,
                        request.expectedVersion(),
                        nextStatus,
                        reason,
                        actor.accountId(),
                        now,
                        now);
        if (updated != 1) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "上报记录并发冲突，请刷新后重试");
        }

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("reportId", reportId.toString());
        details.put("decision", decision);
        if (reason != null) {
            details.put("reason", reason);
        }
        if (affectedIncidentId != null) {
            details.put("incidentId", affectedIncidentId.toString());
        }
        auditTrailService.recordFact(
                "INCIDENT",
                reportId,
                request.expectedVersion() + 1,
                1,
                factKind,
                report.getOccurredCampusId(),
                actor.accountId(),
                now,
                fromStatus,
                nextStatus,
                affectedIncidentId,
                null,
                null,
                "ADMIN",
                writeJson(details));

        if (normalizedKey != null) {
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("decision", decision);
            summary.put("reportId", reportId.toString());
            if (affectedIncidentId != null) {
                summary.put("incidentId", affectedIncidentId.toString());
            }
            commandReceiptService.recordReceipt(
                    actor.accountId(),
                    OP_REVIEW_REPORT,
                    normalizedKey,
                    requestDigest,
                    null,
                    affectedIncidentId != null ? affectedIncidentId : reportId,
                    writeJson(summary),
                    now);
        }

        ReportDetailResponse reportDetail = loadReportDetail(reportId);
        IncidentSummaryVO incidentVo =
                affectedIncidentId == null ? null : loadIncidentSummary(affectedIncidentId);
        return new ReviewReportResponse(false, decision, reportDetail, incidentVo);
    }

    private ReviewReportResponse buildReviewReplayResponse(
            AuthenticatedActor actor, UUID reportId, CommandReceiptRecord receipt) {
        ReportDetailResponse detail = getReportDetail(actor, reportId);
        String decision = null;
        UUID incidentId = null;
        try {
            JsonNode summary = objectMapper.readTree(receipt.responseSummaryJson());
            decision = summary.path("decision").asText(null);
            String incStr = summary.path("incidentId").asText(null);
            if (incStr != null && !incStr.isBlank()) {
                incidentId = UUID.fromString(incStr);
            }
        } catch (Exception ignored) {
            // Fallback to current link
        }
        if (incidentId == null && detail.currentLink() != null) {
            incidentId = detail.currentLink().incidentId();
        }
        IncidentSummaryVO incidentVo =
                incidentId == null ? null : loadIncidentSummary(incidentId);
        return new ReviewReportResponse(true, decision, detail, incidentVo);
    }

    private UUID resolveInitialPrimaryWarning(
            AuthenticatedActor actor,
            IncidentReportDO report,
            UUID explicitPrimaryWarningId,
            boolean adoptSourceWarning) {
        if (explicitPrimaryWarningId != null) {
            AdminNoticeSnapshot notice =
                    noticeLookupService
                            .findVisibleNoticeForAdmin(actor, explicitPrimaryWarningId)
                            .orElseThrow(() -> BizException.notFound("指定的主预警不存在或不在当前管理校区范围内"));
            if (!"WARNING".equals(notice.kind())) {
                throw BizException.validationError("主预警必须关联 WARNING 类型的预警通知");
            }
            return notice.noticeId();
        }
        if (adoptSourceWarning && report.getSourceDeliveryId() != null) {
            Optional<ReceivedDeliverySnapshot> deliveryOpt =
                    noticeLookupService.findDeliveryById(report.getSourceDeliveryId());
            if (deliveryOpt.isPresent() && "WARNING".equals(deliveryOpt.get().noticeKind())) {
                return deliveryOpt.get().noticeId();
            }
        }
        return null;
    }

    private List<UUID> normalizeAndValidateAttachments(
            AuthenticatedActor actor, List<UUID> rawIds) {
        if (rawIds == null || rawIds.isEmpty()) {
            return List.of();
        }
        if (rawIds.stream().anyMatch(Objects::isNull)) {
            throw BizException.validationError("attachmentIds 不能包含空值");
        }
        List<UUID> deduped = new ArrayList<>(new LinkedHashSet<>(rawIds));
        if (deduped.size() > 10) {
            throw BizException.validationError("单次最多关联 10 个附件");
        }
        for (UUID fileId : deduped) {
            FileAssetSnapshot file =
                    fileAssetService
                            .findSnapshot(fileId)
                            .orElseThrow(() -> BizException.notFound("附件不存在或无权关联"));
            if (!actor.accountId().equals(file.uploaderId())) {
                throw BizException.notFound("附件不存在或无权关联");
            }
            if (file.purpose() != FilePurpose.REPORT_ATTACHMENT
                    || !FileAssetService.VALIDATION_STATUS_PASSED.equals(file.validationStatus())) {
                throw BizException.validationError("仅允许关联校验通过的 REPORT_ATTACHMENT 文件");
            }
        }
        return List.copyOf(deduped);
    }

    private ReportDetailResponse loadReportDetail(UUID reportId) {
        ReportSummaryRow row = reportMapper.selectSummaryById(reportId);
        if (row == null) {
            throw BizException.notFound("上报记录不存在");
        }
        return assembleReportDetail(row);
    }

    private ReportDetailResponse assembleReportDetail(ReportSummaryRow row) {
        List<ReportAttachmentRow> allAttachments = attachmentMapper.selectByReportId(row.getReportId());
        List<ReportSupplementRow> supplementRows = supplementMapper.selectByReportId(row.getReportId());

        List<ReportAttachmentVO> initialAttachments =
                allAttachments.stream()
                        .filter(a -> a.getSupplementId() == null)
                        .map(ReportService::toAttachmentVo)
                        .toList();

        Map<UUID, List<ReportAttachmentVO>> attachmentsBySupplement =
                allAttachments.stream()
                        .filter(a -> a.getSupplementId() != null)
                        .collect(
                                Collectors.groupingBy(
                                        ReportAttachmentRow::getSupplementId,
                                        LinkedHashMap::new,
                                        Collectors.mapping(
                                                ReportService::toAttachmentVo, Collectors.toList())));

        List<ReportSupplementVO> supplements =
                supplementRows.stream()
                        .map(
                                s ->
                                        new ReportSupplementVO(
                                                s.getSupplementId(),
                                                s.getAuthorId(),
                                                s.getAuthorName(),
                                                s.getContent(),
                                                formatUtc(s.getCreatedAt()),
                                                attachmentsBySupplement.getOrDefault(
                                                        s.getSupplementId(), List.of())))
                        .toList();

        ReportSourceDeliveryVO sourceDelivery =
                row.getSourceDeliveryId() == null
                        ? null
                        : new ReportSourceDeliveryVO(
                                row.getSourceDeliveryId(),
                                row.getSourceNoticeId(),
                                row.getSourceNoticeKind(),
                                row.getSourceDeliverySeq() == null ? 1 : row.getSourceDeliverySeq(),
                                row.getSourceNoticeTitle(),
                                formatNullableUtc(row.getSourceDeliveryPublishedAt()));

        ReportCurrentLinkVO currentLink =
                row.getCurrentIncidentId() == null
                        ? null
                        : new ReportCurrentLinkVO(
                                row.getCurrentLinkId(),
                                row.getCurrentIncidentId(),
                                row.getCurrentIncidentCampusId(),
                                row.getCurrentIncidentPhase(),
                                row.getCurrentIncidentRisk(),
                                formatNullableUtc(row.getCurrentLinkedAt()),
                                row.getCurrentLinkReason());

        return new ReportDetailResponse(
                row.getReportId(),
                row.getReporterId(),
                row.getReporterName(),
                row.getOccurredCampusId(),
                row.getOccurredCampusCode(),
                row.getOccurredCampusName(),
                row.getLocation(),
                row.getDescription(),
                formatNullableUtc(row.getObservedAt()),
                formatUtc(row.getSubmittedAt()),
                sourceDelivery,
                row.getReviewStatus(),
                row.getReviewReason(),
                row.getReviewedBy(),
                row.getReviewedByName(),
                formatNullableUtc(row.getReviewedAt()),
                currentLink,
                initialAttachments,
                supplements,
                row.getVersion() == null ? 1L : row.getVersion());
    }

    private IncidentSummaryVO loadIncidentSummary(UUID incidentId) {
        IncidentSummaryRow row = incidentMapper.selectSummaryById(incidentId);
        return row == null ? null : IncidentService.toIncidentSummary(row);
    }

    private Set<UUID> resolveAdminFilterCampuses(AuthenticatedActor actor, UUID requestedCampusId) {
        if (requestedCampusId != null) {
            authorizationService.requireAdminCampusGrant(actor, requestedCampusId);
            return Set.of(requestedCampusId);
        }
        return actor.authorizedCampusIds();
    }

    static ReportAttachmentVO toAttachmentVo(ReportAttachmentRow row) {
        return new ReportAttachmentVO(
                row.getFileId(),
                row.getOriginalFilename(),
                row.getMediaType(),
                safeLong(row.getSize()),
                formatUtc(row.getCreatedAt()));
    }

    private static ReportListItemVO toListItem(ReportSummaryRow row) {
        return new ReportListItemVO(
                row.getReportId(),
                row.getReporterId(),
                row.getReporterName(),
                row.getOccurredCampusId(),
                row.getOccurredCampusCode(),
                row.getOccurredCampusName(),
                row.getLocation(),
                row.getDescription(),
                formatNullableUtc(row.getObservedAt()),
                formatUtc(row.getSubmittedAt()),
                row.getSourceDeliveryId(),
                row.getSourceNoticeId(),
                row.getSourceNoticeTitle(),
                row.getSourceNoticeKind(),
                row.getReviewStatus(),
                row.getReviewReason(),
                formatNullableUtc(row.getReviewedAt()),
                row.getCurrentIncidentId(),
                safeLong(row.getAttachmentCount()),
                safeLong(row.getSupplementCount()),
                row.getVersion() == null ? 1L : row.getVersion());
    }

    private static String buildPersonalStatusSummary(ReportSummaryRow row) {
        return switch (row.getReviewStatus()) {
            case STATUS_PENDING_REVIEW -> "您的上报已提交，等待发生地值班管理员审核受理";
            case STATUS_NEEDS_INFO -> "值班管理员要求补充现场信息，请尽快补充说明或照片";
            case STATUS_DECLINED -> "该上报经审核不予受理，具体原因见审核说明";
            case STATUS_ACCEPTED -> {
                String phaseText =
                        switch (row.getCurrentIncidentPhase() == null
                                ? PHASE_ACCEPTED
                                : row.getCurrentIncidentPhase()) {
                            case "IN_PROGRESS" -> "处置中";
                            case "CLOSED" -> "已结案";
                            default -> "已受理";
                        };
                String riskText =
                        row.getCurrentIncidentRisk() == null
                                ? "待定级"
                                : switch (row.getCurrentIncidentRisk()) {
                                    case "HIGH" -> "高风险";
                                    case "MEDIUM" -> "中风险";
                                    case "LOW" -> "低风险";
                                    default -> row.getCurrentIncidentRisk();
                                };
                yield "您的上报已受理并进入事件跟踪（当前阶段：" + phaseText + "，风险等级：" + riskText + "）";
            }
            default -> "已提交";
        };
    }

    private static String trimRequired(String raw, int maxLen, String emptyMsg) {
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.isEmpty()) {
            throw BizException.validationError(emptyMsg);
        }
        if (trimmed.length() > maxLen) {
            throw BizException.validationError("输入内容长度不能超过 " + maxLen + " 字符");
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

    private static String normalizeOptionalReviewStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if (!VALID_REVIEW_STATUSES.contains(normalized)) {
            throw BizException.validationError(
                    "reviewStatus 仅支持 PENDING_REVIEW、NEEDS_INFO、ACCEPTED 或 DECLINED");
        }
        return normalized;
    }

    private static String normalizeDecision(String raw) {
        String normalized = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!VALID_DECISIONS.contains(normalized)) {
            throw BizException.validationError(
                    "decision 仅支持 REQUEST_INFO、DECLINE、ACCEPT_NEW_INCIDENT 或 MERGE_INTO_INCIDENT");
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

    private static String computeCreateReportDigest(
            UUID occurredCampusId,
            String location,
            String description,
            Instant observedAt,
            UUID sourceDeliveryId,
            List<UUID> attachmentIds) {
        String canonical =
                "CREATE_REPORT:v1|"
                        + occurredCampusId
                        + "|"
                        + location
                        + "|"
                        + description
                        + "|"
                        + (observedAt == null ? "" : formatUtc(observedAt))
                        + "|"
                        + (sourceDeliveryId == null ? "" : sourceDeliveryId)
                        + "|"
                        + attachmentIds.stream()
                                .map(UUID::toString)
                                .collect(Collectors.joining(","));
        return TokenDigester.sha256Hex(canonical);
    }

    private static String computeSupplementDigest(
            UUID reportId, String content, List<UUID> attachmentIds) {
        String canonical =
                "ADD_SUPPLEMENT:v1|"
                        + reportId
                        + "|"
                        + content
                        + "|"
                        + attachmentIds.stream()
                                .map(UUID::toString)
                                .collect(Collectors.joining(","));
        return TokenDigester.sha256Hex(canonical);
    }

    private static String computeReviewDigest(
            UUID reportId, String decision, ReviewReportRequest request, String reason) {
        String canonical =
                "REVIEW_REPORT:v1|"
                        + reportId
                        + "|"
                        + decision
                        + "|"
                        + request.expectedVersion()
                        + "|"
                        + (request.targetIncidentId() == null ? "" : request.targetIncidentId())
                        + "|"
                        + (request.primaryWarningId() == null ? "" : request.primaryWarningId())
                        + "|"
                        + Boolean.TRUE.equals(request.adoptSourceWarning())
                        + "|"
                        + (reason == null ? "" : reason);
        return TokenDigester.sha256Hex(canonical);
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
