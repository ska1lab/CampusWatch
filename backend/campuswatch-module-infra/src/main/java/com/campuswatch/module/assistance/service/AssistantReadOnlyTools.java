package com.campuswatch.module.assistance.service;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.identity.controller.vo.CampusResponderListResponse;
import com.campuswatch.module.incident.controller.vo.IncidentDetailResponse;
import com.campuswatch.module.incident.controller.vo.ReportDetailResponse;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSearchResponse;
import java.util.UUID;

/**
 * Strict read-only tool boundary for agent orchestration. All implementations delegate exclusively
 * to application services with the caller's live AuthenticatedActor scope; no write tools exist.
 */
public interface AssistantReadOnlyTools {

    String TOOL_GET_INCIDENT_SUMMARY = "get_incident_summary";
    String TOOL_GET_REPORT_SUMMARY = "get_report_summary";
    String TOOL_SEARCH_ACTIVE_CLAUSES = "search_active_clauses";
    String TOOL_LIST_CAMPUS_RESPONDERS = "list_campus_responders";

    IncidentDetailResponse getIncidentSummary(AuthenticatedActor actor, UUID incidentId);

    ReportDetailResponse getReportSummary(AuthenticatedActor actor, UUID reportId);

    KnowledgeSearchResponse searchActiveClauses(
            AuthenticatedActor actor, String query, UUID campusId, int topK);

    CampusResponderListResponse listCampusResponders(AuthenticatedActor actor, UUID campusId);
}
