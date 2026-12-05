package com.campuswatch.module.assistance.service;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.identity.controller.vo.CampusResponderListResponse;
import com.campuswatch.module.identity.service.CampusDirectoryService;
import com.campuswatch.module.incident.controller.vo.IncidentDetailResponse;
import com.campuswatch.module.incident.controller.vo.ReportDetailResponse;
import com.campuswatch.module.incident.service.IncidentService;
import com.campuswatch.module.incident.service.ReportService;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSearchRequest;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSearchResponse;
import com.campuswatch.module.knowledge.service.KnowledgeSearchService;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Default read-only tool gateway invoking domain application services strictly under the caller's
 * live authorization context.
 */
@Component
public class ServiceBackedAssistantReadOnlyTools implements AssistantReadOnlyTools {

    private final IncidentService incidentService;
    private final ReportService reportService;
    private final KnowledgeSearchService knowledgeSearchService;
    private final CampusDirectoryService campusDirectoryService;

    public ServiceBackedAssistantReadOnlyTools(
            IncidentService incidentService,
            ReportService reportService,
            KnowledgeSearchService knowledgeSearchService,
            CampusDirectoryService campusDirectoryService) {
        this.incidentService = incidentService;
        this.reportService = reportService;
        this.knowledgeSearchService = knowledgeSearchService;
        this.campusDirectoryService = campusDirectoryService;
    }

    @Override
    public IncidentDetailResponse getIncidentSummary(AuthenticatedActor actor, UUID incidentId) {
        return incidentService.getIncidentDetail(actor, incidentId);
    }

    @Override
    public ReportDetailResponse getReportSummary(AuthenticatedActor actor, UUID reportId) {
        return reportService.getReportDetail(actor, reportId);
    }

    @Override
    public KnowledgeSearchResponse searchActiveClauses(
            AuthenticatedActor actor, String query, UUID campusId, int topK) {
        return knowledgeSearchService.search(
                actor, new KnowledgeSearchRequest(query, campusId, null, topK, null));
    }

    @Override
    public CampusResponderListResponse listCampusResponders(
            AuthenticatedActor actor, UUID campusId) {
        return campusDirectoryService.listCampusResponders(actor, campusId);
    }
}
