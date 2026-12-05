package com.campuswatch.module.incident.controller;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.security.CurrentActor;
import com.campuswatch.framework.web.trace.TraceIdFilter;
import com.campuswatch.module.incident.controller.vo.CreateReportRequest;
import com.campuswatch.module.incident.controller.vo.CreateReportSupplementRequest;
import com.campuswatch.module.incident.controller.vo.CorrectReportLinkRequest;
import com.campuswatch.module.incident.controller.vo.CorrectReportLinkResponse;
import com.campuswatch.module.incident.controller.vo.ReportLinkHistoryResponse;
import com.campuswatch.module.incident.controller.vo.ReportDetailResponse;
import com.campuswatch.module.incident.controller.vo.ReportListResponse;
import com.campuswatch.module.incident.controller.vo.ReportProgressResponse;
import com.campuswatch.module.incident.controller.vo.ReviewReportRequest;
import com.campuswatch.module.incident.controller.vo.ReviewReportResponse;
import com.campuswatch.module.incident.service.ReportService;
import com.campuswatch.module.incident.service.ReportLinkCorrectionService;
import com.campuswatch.module.incident.service.ReportService.ReportWriteResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/reports")
public class ReportController {

    private final ReportService reportService;
    private final ReportLinkCorrectionService correctionService;

    public ReportController(ReportService reportService, ReportLinkCorrectionService correctionService) {
        this.reportService = reportService;
        this.correctionService = correctionService;
    }

    @PostMapping("/{reportId}/link-corrections")
    public ResponseEntity<CorrectReportLinkResponse> correctLink(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable UUID reportId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody CorrectReportLinkRequest request) {
        CorrectReportLinkResponse response = correctionService.correct(actor, reportId, request, key);
        return ResponseEntity.status(response.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(response);
    }

    @GetMapping("/{reportId}/link-history")
    public ReportLinkHistoryResponse linkHistory(
            @CurrentActor AuthenticatedActor actor, @PathVariable UUID reportId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return correctionService.history(actor, reportId, page, size);
    }

    @PostMapping
    public ResponseEntity<ReportDetailResponse> createReport(
            @CurrentActor AuthenticatedActor actor,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateReportRequest request,
            HttpServletRequest httpRequest) {
        ReportWriteResult result =
                reportService.createReport(
                        actor, request, idempotencyKey, TraceIdFilter.resolveTraceId(httpRequest));
        HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(result.response());
    }

    @GetMapping
    public ReportListResponse listReports(
            @CurrentActor AuthenticatedActor actor,
            @RequestParam(required = false) UUID campusId,
            @RequestParam(required = false) String reviewStatus,
            @RequestParam(required = false) UUID incidentId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return reportService.listReports(actor, campusId, reviewStatus, incidentId, page, size);
    }

    @GetMapping("/{reportId}")
    public ReportDetailResponse getReportDetail(
            @CurrentActor AuthenticatedActor actor, @PathVariable UUID reportId) {
        return reportService.getReportDetail(actor, reportId);
    }

    @PostMapping("/{reportId}/supplements")
    public ResponseEntity<ReportDetailResponse> addSupplement(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable UUID reportId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateReportSupplementRequest request,
            HttpServletRequest httpRequest) {
        ReportWriteResult result =
                reportService.addSupplement(
                        actor,
                        reportId,
                        request,
                        idempotencyKey,
                        TraceIdFilter.resolveTraceId(httpRequest));
        HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(result.response());
    }

    @GetMapping("/{reportId}/progress")
    public ReportProgressResponse getReportProgress(
            @CurrentActor AuthenticatedActor actor, @PathVariable UUID reportId) {
        return reportService.getReportProgress(actor, reportId);
    }

    @PostMapping("/{reportId}/reviews")
    public ResponseEntity<ReviewReportResponse> reviewReport(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable UUID reportId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ReviewReportRequest request,
            HttpServletRequest httpRequest) {
        ReviewReportResponse response =
                reportService.reviewReport(
                        actor,
                        reportId,
                        request,
                        idempotencyKey,
                        TraceIdFilter.resolveTraceId(httpRequest));
        return ResponseEntity.ok(response);
    }
}
