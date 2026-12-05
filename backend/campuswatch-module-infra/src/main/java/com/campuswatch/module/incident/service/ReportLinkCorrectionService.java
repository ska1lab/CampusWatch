package com.campuswatch.module.incident.service;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.common.security.TokenDigester;
import com.campuswatch.module.identity.service.CampusDirectoryService;
import com.campuswatch.module.identity.service.IdentityAuthorizationService;
import com.campuswatch.module.incident.controller.vo.CorrectReportLinkRequest;
import com.campuswatch.module.incident.controller.vo.CorrectReportLinkResponse;
import com.campuswatch.module.incident.controller.vo.ReportLinkHistoryResponse;
import com.campuswatch.module.incident.dal.IncidentMapper;
import com.campuswatch.module.incident.dal.IncidentReportMapper;
import com.campuswatch.module.incident.dal.ReportIncidentLinkMapper;
import com.campuswatch.module.incident.dal.dataobject.IncidentDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentReportDO;
import com.campuswatch.module.incident.dal.dataobject.ReportIncidentLinkDO;
import com.campuswatch.module.tracking.service.AuditTrailService;
import com.campuswatch.module.tracking.service.CommandReceiptRecord;
import com.campuswatch.module.tracking.service.CommandReceiptService;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;
import tools.jackson.databind.ObjectMapper;

@Service
public class ReportLinkCorrectionService {
    private static final String OPERATION = "CORRECT_REPORT_LINK";
    private final IncidentReportMapper reports;
    private final ReportIncidentLinkMapper links;
    private final IncidentMapper incidents;
    private final CampusDirectoryService campuses;
    private final IdentityAuthorizationService authorization;
    private final CommandReceiptService receipts;
    private final AuditTrailService audit;
    private final TransactionOperations transactions;
    private final ObjectMapper json;
    private final Clock clock;

    public ReportLinkCorrectionService(
            IncidentReportMapper reports, ReportIncidentLinkMapper links, IncidentMapper incidents,
            CampusDirectoryService campuses, IdentityAuthorizationService authorization,
            CommandReceiptService receipts, AuditTrailService audit, TransactionOperations transactions,
            ObjectMapper json, Clock clock) {
        this.reports = reports;
        this.links = links;
        this.incidents = incidents;
        this.campuses = campuses;
        this.authorization = authorization;
        this.receipts = receipts;
        this.audit = audit;
        this.transactions = transactions;
        this.json = json;
        this.clock = clock;
    }

    public CorrectReportLinkResponse correct(
            AuthenticatedActor actor, UUID reportId, CorrectReportLinkRequest request, String key) {
        authorization.requireRole(actor, ActorRole.DUTY_ADMIN);
        if (key == null || key.isBlank() || key.trim().length() > 128) {
            throw BizException.validationError("必须提供长度 1–128 的 Idempotency-Key");
        }
        String kind = request.targetKind().trim().toUpperCase(Locale.ROOT);
        String reason = request.reason().trim();
        if (reason.isEmpty() || reason.length() > 1000) {
            throw BizException.validationError("纠正理由长度必须为 1–1000 字符");
        }
        if (!("EXISTING".equals(kind) && request.targetIncidentId() != null
                        && request.expectedTargetIncidentVersion() != null
                        && request.expectedTargetIncidentVersion() >= 1 && request.targetCampusId() == null)
                && !("NEW".equals(kind) && request.targetCampusId() != null
                        && request.targetIncidentId() == null && request.expectedTargetIncidentVersion() == null)) {
            throw BizException.validationError("目标类型与目标字段不匹配");
        }
        CorrectReportLinkRequest normalized = new CorrectReportLinkRequest(
                request.expectedReportVersion(), request.expectedCurrentIncidentId(), kind,
                request.targetIncidentId(), request.targetCampusId(), request.expectedTargetIncidentVersion(), reason);
        String digest = TokenDigester.sha256Hex(reportId + "|" + writeJson(normalized));
        String normalizedKey = key.trim();
        try {
            return transactions.execute(status -> execute(actor, reportId, normalized, normalizedKey, digest));
        } catch (DataIntegrityViolationException ex) {
            return replay(actor, normalizedKey, digest);
        }
    }

    private CorrectReportLinkResponse execute(
            AuthenticatedActor actor, UUID reportId, CorrectReportLinkRequest request, String key, String digest) {
        IncidentReportDO report = reports.selectByIdForUpdate(reportId);
        if (report == null || !actor.hasCampusGrant(report.getOccurredCampusId())) {
            throw BizException.notFound("上报不存在或不在当前管理校区范围内");
        }
        if (receipts.findByActorOperationAndKey(actor.accountId(), OPERATION, key).isPresent()) {
            return replay(actor, key, digest);
        }
        ReportIncidentLinkDO previous = links.selectActiveByReportId(reportId);
        if (!"ACCEPTED".equals(report.getReviewStatus()) || previous == null
                || !previous.getIncidentId().equals(request.expectedCurrentIncidentId())
                || !report.getVersion().equals(request.expectedReportVersion())) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "上报归属已变化，请刷新后重试");
        }
        IncidentDO oldIncident = visibleIncident(actor, previous.getIncidentId(), false);
        IncidentDO target = null;
        if ("EXISTING".equals(request.targetKind())) {
            if (previous.getIncidentId().equals(request.targetIncidentId())) {
                throw BizException.validationError("目标事件不能与原事件相同");
            }
            visibleIncident(actor, request.targetIncidentId(), false);
            List<UUID> ordered = List.of(previous.getIncidentId(), request.targetIncidentId()).stream().sorted().toList();
            IncidentDO first = visibleIncident(actor, ordered.get(0), true);
            IncidentDO second = visibleIncident(actor, ordered.get(1), true);
            oldIncident = first.getId().equals(previous.getIncidentId()) ? first : second;
            target = first.getId().equals(request.targetIncidentId()) ? first : second;
            if ("CLOSED".equals(target.getPhase()) || !target.getVersion().equals(request.expectedTargetIncidentVersion())) {
                throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "目标事件已结案或版本已变化");
            }
        } else {
            if (!actor.hasCampusGrant(request.targetCampusId())
                    || campuses.findSnapshotsByIds(Set.of(request.targetCampusId())).isEmpty()) {
                throw BizException.notFound("目标校区不存在或不在当前管理范围内");
            }
            oldIncident = visibleIncident(actor, previous.getIncidentId(), true);
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (target == null) {
            target = new IncidentDO();
            target.setId(UUID.randomUUID());
            target.setCampusId(request.targetCampusId());
            target.setPhase("ACCEPTED");
            target.setAcceptedAt(now);
            target.setAcceptedBy(actor.accountId());
            target.setIntakeReportId(reportId);
            target.setFirstReportedAt(report.getSubmittedAt());
            target.setVersion(1L);
            target.setUpdatedAt(now);
            incidents.insertIncident(target);
        } else if (incidents.bumpVersion(target.getId(), target.getVersion(), now) != 1) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "目标事件已变化");
        }
        if (incidents.bumpVersion(oldIncident.getId(), oldIncident.getVersion(), now) != 1
                || links.endLink(previous.getId(), now) != 1
                || reports.bumpVersion(reportId, report.getVersion(), now) != 1) {
            throw BizException.conflict(ErrorCode.VERSION_CONFLICT, "上报归属已变化，请刷新后重试");
        }
        ReportIncidentLinkDO next = new ReportIncidentLinkDO();
        next.setId(UUID.randomUUID());
        next.setReportId(reportId);
        next.setIncidentId(target.getId());
        next.setValidFrom(now);
        next.setOperatorId(actor.accountId());
        next.setReason(request.reason());
        links.insertLink(next);

        for (int i = 0; i < 2; i++) {
            IncidentDO incident = i == 0 ? oldIncident : target;
            String details = writeJson(Map.of("reportId", reportId,
                    "direction", i == 0 ? "REMOVED" : "ADDED", "reason", request.reason()));
            audit.recordFact("INCIDENT", reportId, report.getVersion() + 1, i + 1,
                    "REPORT_LINK_CORRECTED", incident.getCampusId(), actor.accountId(), now,
                    null, null, incident.getId(), null, null, "ADMIN", details);
        }
        ReceiptSummary summary = new ReceiptSummary(reportId, report.getVersion() + 1,
                oldIncident.getId(), target.getId(), next.getId(), now.toString(),
                report.getOccurredCampusId(), oldIncident.getCampusId(), target.getCampusId());
        CommandReceiptRecord receipt = receipts.recordReceipt(actor.accountId(), OPERATION, key, digest,
                null, next.getId(), writeJson(summary), now);
        return response(false, receipt.receiptId(), summary);
    }

    private CorrectReportLinkResponse replay(AuthenticatedActor actor, String key, String digest) {
        CommandReceiptRecord receipt = receipts.findByActorOperationAndKey(actor.accountId(), OPERATION, key)
                .orElseThrow(() -> BizException.conflict(ErrorCode.VERSION_CONFLICT, "并发纠正冲突，请刷新后重试"));
        if (!receipt.requestDigest().equals(digest)) {
            throw BizException.conflict(ErrorCode.IDEMPOTENCY_CONFLICT, "同一幂等键对应不同请求");
        }
        ReceiptSummary summary = json.readValue(receipt.responseSummaryJson(), ReceiptSummary.class);
        if (!actor.hasCampusGrant(summary.reportCampusId()) || !actor.hasCampusGrant(summary.previousCampusId())
                || !actor.hasCampusGrant(summary.targetCampusId())) {
            throw BizException.notFound("上报或事件不在当前管理校区范围内");
        }
        return response(true, receipt.receiptId(), summary);
    }

    public ReportLinkHistoryResponse history(AuthenticatedActor actor, UUID reportId, int page, int size) {
        authorization.requireRole(actor, ActorRole.DUTY_ADMIN);
        if (page < 1 || size < 1 || size > 100) {
            throw BizException.validationError("page 必须大于 0，size 必须为 1–100");
        }
        IncidentReportDO report = reports.selectById(reportId);
        if (report == null || !actor.hasCampusGrant(report.getOccurredCampusId())) {
            throw BizException.notFound("上报不存在或不在当前管理校区范围内");
        }
        if (links.selectHistoryCampuses(reportId).stream().anyMatch(id -> !actor.hasCampusGrant(id))) {
            throw BizException.notFound("上报或历史事件不在当前管理校区范围内");
        }
        long total = links.countHistory(reportId);
        long offset = ((long) page - 1) * size;
        List<ReportLinkHistoryResponse.Item> items = links.selectHistoryPage(reportId, size, offset).stream().map(link -> {
            IncidentDO incident = visibleIncident(actor, link.getIncidentId(), false);
            return new ReportLinkHistoryResponse.Item(link.getId(), incident.getId(), incident.getCampusId(),
                    link.getValidFrom().toString(), link.getValidTo() == null ? null : link.getValidTo().toString(),
                    link.getOperatorId(), link.getReason());
        }).toList();
        return new ReportLinkHistoryResponse(reportId, page, size, total, items);
    }

    private IncidentDO visibleIncident(AuthenticatedActor actor, UUID id, boolean lock) {
        IncidentDO incident = lock ? incidents.selectByIdForUpdate(id) : incidents.selectById(id);
        if (incident == null || !actor.hasCampusGrant(incident.getCampusId())) {
            throw BizException.notFound("事件不存在或不在当前管理校区范围内");
        }
        return incident;
    }

    private static CorrectReportLinkResponse response(boolean replayed, UUID receiptId, ReceiptSummary summary) {
        return new CorrectReportLinkResponse(replayed, receiptId, summary.reportId(), summary.reportVersion(),
                summary.previousIncidentId(), summary.incidentId(), summary.linkId(), summary.correctedAt());
    }

    private String writeJson(Object value) {
        return json.writeValueAsString(value);
    }

    private record ReceiptSummary(UUID reportId, long reportVersion, UUID previousIncidentId,
            UUID incidentId, UUID linkId, String correctedAt, UUID reportCampusId,
            UUID previousCampusId, UUID targetCampusId) {}
}
