package com.campuswatch.module.incident;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.config.WebFrameworkAutoConfiguration;
import com.campuswatch.framework.web.security.SessionAuthenticator;
import com.campuswatch.module.incident.controller.IncidentController;
import com.campuswatch.module.incident.controller.ReportController;
import com.campuswatch.module.incident.controller.vo.ExecuteRiskDecisionResponse;
import com.campuswatch.module.incident.controller.vo.IncidentDetailResponse;
import com.campuswatch.module.incident.controller.vo.IncidentListResponse;
import com.campuswatch.module.incident.controller.vo.IncidentSummaryVO;
import com.campuswatch.module.incident.controller.vo.ReportDetailResponse;
import com.campuswatch.module.incident.controller.vo.ReportListResponse;
import com.campuswatch.module.incident.controller.vo.ReportProgressResponse;
import com.campuswatch.module.incident.controller.vo.ReviewReportResponse;
import com.campuswatch.module.incident.controller.vo.RiskDecisionVO;
import com.campuswatch.module.incident.service.IncidentService;
import com.campuswatch.module.incident.service.ReportService;
import com.campuswatch.module.incident.service.ReportLinkCorrectionService;
import com.campuswatch.module.incident.service.ReportService.ReportWriteResult;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest({ReportController.class, IncidentController.class})
@Import(WebFrameworkAutoConfiguration.class)
class ReportAndIncidentControllerTest {

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final UUID ADMIN_ID = UUID.fromString("22222222-2222-4222-8222-000000000002");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-4222-8222-000000000004");
    private static final UUID REPORT_ID = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000001");
    private static final UUID INCIDENT_ID = UUID.fromString("cccccccc-cccc-4ccc-8ccc-000000000001");
    private static final UUID CONF_ID = UUID.fromString("eeeeeeee-eeee-4eee-8eee-000000000001");
    private static final UUID DECISION_ID = UUID.fromString("dddddddd-dddd-4ddd-8ddd-000000000001");
    private static final UUID RECEIPT_ID = UUID.fromString("ffffffff-ffff-4fff-8fff-000000000001");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SessionAuthenticator sessionAuthenticator;

    @MockitoBean
    private ReportService reportService;

    @MockitoBean
    private ReportLinkCorrectionService correctionService;

    @MockitoBean
    private IncidentService incidentService;

    @Test
    void reportEndpointsEnforceValidationAndReturnContractStatuses() throws Exception {
        AuthenticatedActor student = studentActor();
        AuthenticatedActor admin = adminActor();
        when(sessionAuthenticator.authenticate("cw_student")).thenReturn(Optional.of(student));
        when(sessionAuthenticator.authenticate("cw_admin")).thenReturn(Optional.of(admin));

        ReportDetailResponse detail = sampleReportDetail();
        when(reportService.createReport(eq(student), any(), eq("rep-key-1"), any()))
                .thenReturn(new ReportWriteResult(detail, false));
        when(reportService.listReports(student, null, null, null, 1, 20))
                .thenReturn(new ReportListResponse(1, 20, 0, List.of()));
        when(reportService.getReportDetail(student, REPORT_ID)).thenReturn(detail);
        when(reportService.addSupplement(eq(student), eq(REPORT_ID), any(), any(), any()))
                .thenReturn(new ReportWriteResult(detail, false));
        when(reportService.getReportProgress(student, REPORT_ID))
                .thenReturn(
                        new ReportProgressResponse(
                                REPORT_ID,
                                EAST_ID,
                                "东校区",
                                "东门地下通道",
                                "2026-12-05T08:30:00Z",
                                "PENDING_REVIEW",
                                null,
                                null,
                                0,
                                0,
                                "等待受理",
                                null));
        when(reportService.reviewReport(eq(admin), eq(REPORT_ID), any(), any(), any()))
                .thenReturn(
                        new ReviewReportResponse(
                                false, "ACCEPT_NEW_INCIDENT", detail, sampleIncidentSummary()));

        mockMvc.perform(
                        post("/api/v1/reports")
                                .header("Authorization", "Bearer cw_student")
                                .header("Idempotency-Key", "rep-key-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "occurredCampusId": "%s",
                                          "location": "东门地下通道北口",
                                          "description": "强降雨导致积水"
                                        }
                                        """
                                                .formatted(EAST_ID)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("X-Trace-Id"))
                .andExpect(jsonPath("$.reportId").value(REPORT_ID.toString()));

        mockMvc.perform(
                        post("/api/v1/reports")
                                .header("Authorization", "Bearer cw_student")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "occurredCampusId": "%s",
                                          "location": "",
                                          "description": "缺少地点"
                                        }
                                        """
                                                .formatted(EAST_ID)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(get("/api/v1/reports").header("Authorization", "Bearer cw_student"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1));

        mockMvc.perform(
                        get("/api/v1/reports/{id}", REPORT_ID)
                                .header("Authorization", "Bearer cw_student"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reportId").value(REPORT_ID.toString()));

        mockMvc.perform(
                        post("/api/v1/reports/{id}/supplements", REPORT_ID)
                                .header("Authorization", "Bearer cw_student")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"content": "补充现场水位高度"}
                                        """))
                .andExpect(status().isCreated());

        mockMvc.perform(
                        get("/api/v1/reports/{id}/progress", REPORT_ID)
                                .header("Authorization", "Bearer cw_student"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusSummary").value("等待受理"));

        mockMvc.perform(
                        post("/api/v1/reports/{id}/reviews", REPORT_ID)
                                .header("Authorization", "Bearer cw_admin")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "decision": "ACCEPT_NEW_INCIDENT",
                                          "expectedVersion": 1,
                                          "reason": "开立新事件"
                                        }
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incident.incidentId").value(INCIDENT_ID.toString()));
    }

    @Test
    void incidentEndpointsReturnContractStatuses() throws Exception {
        AuthenticatedActor admin = adminActor();
        when(sessionAuthenticator.authenticate("cw_admin")).thenReturn(Optional.of(admin));

        IncidentSummaryVO summary = sampleIncidentSummary();
        IncidentDetailResponse detail =
                new IncidentDetailResponse(
                        INCIDENT_ID,
                        EAST_ID,
                        "EAST",
                        "东校区",
                        "东门地下通道",
                        "ACCEPTED",
                        null,
                        null,
                        "2026-12-05T08:35:00Z",
                        ADMIN_ID,
                        "李华",
                        REPORT_ID,
                        "2026-12-05T08:30:00Z",
                        null,
                        null,
                        1L,
                        List.of(),
                        List.of());
        when(incidentService.listIncidents(admin, null, null, null, 1, 20))
                .thenReturn(new IncidentListResponse(1, 20, 1, List.of(summary)));
        when(incidentService.getIncidentDetail(admin, INCIDENT_ID)).thenReturn(detail);
        when(incidentService.updatePrimaryWarning(eq(admin), eq(INCIDENT_ID), any(), any()))
                .thenReturn(detail);
        when(incidentService.executeRiskDecision(
                        eq(admin), eq(INCIDENT_ID), any(), eq("risk-key-1"), any()))
                .thenReturn(
                        new ExecuteRiskDecisionResponse(
                                false,
                                RECEIPT_ID,
                                new RiskDecisionVO(
                                        DECISION_ID,
                                        INCIDENT_ID,
                                        null,
                                        "HIGH",
                                        "现场积水35cm",
                                        List.of(),
                                        "主出入口受阻",
                                        CONF_ID,
                                        ADMIN_ID,
                                        "李华",
                                        "2026-12-05T08:40:00Z"),
                                summary));

        mockMvc.perform(get("/api/v1/incidents").header("Authorization", "Bearer cw_admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1));

        mockMvc.perform(
                        get("/api/v1/incidents/{id}", INCIDENT_ID)
                                .header("Authorization", "Bearer cw_admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incidentId").value(INCIDENT_ID.toString()));

        mockMvc.perform(
                        put("/api/v1/incidents/{id}/primary-warning", INCIDENT_ID)
                                .header("Authorization", "Bearer cw_admin")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "primaryWarningId": null,
                                          "expectedVersion": 1,
                                          "reason": "清除主预警"
                                        }
                                        """))
                .andExpect(status().isOk());

        mockMvc.perform(
                        post("/api/v1/incidents/{id}/risk-decisions", INCIDENT_ID)
                                .header("Authorization", "Bearer cw_admin")
                                .header("Idempotency-Key", "risk-key-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "confirmationId": "%s",
                                          "expectedIncidentVersion": 1
                                        }
                                        """
                                                .formatted(CONF_ID)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.decision.newRisk").value("HIGH"));
    }

    private static AuthenticatedActor studentActor() {
        return new AuthenticatedActor(
                STUDENT_ID,
                "student.east1",
                "陈晨",
                ActorRole.STUDENT_STAFF,
                EAST_ID,
                Set.of(),
                UUID.randomUUID(),
                Instant.parse("2026-12-06T08:00:00Z"));
    }

    private static AuthenticatedActor adminActor() {
        return new AuthenticatedActor(
                ADMIN_ID,
                "admin.east",
                "李华",
                ActorRole.DUTY_ADMIN,
                EAST_ID,
                Set.of(EAST_ID),
                UUID.randomUUID(),
                Instant.parse("2026-12-06T08:00:00Z"));
    }

    private static ReportDetailResponse sampleReportDetail() {
        return new ReportDetailResponse(
                REPORT_ID,
                STUDENT_ID,
                "陈晨",
                EAST_ID,
                "EAST",
                "东校区",
                "东门地下通道北口",
                "强降雨导致积水",
                null,
                "2026-12-05T08:30:00Z",
                null,
                "PENDING_REVIEW",
                null,
                null,
                null,
                null,
                null,
                List.of(),
                List.of(),
                1L);
    }

    private static IncidentSummaryVO sampleIncidentSummary() {
        return new IncidentSummaryVO(
                INCIDENT_ID,
                EAST_ID,
                "EAST",
                "东校区",
                "东门地下通道北口",
                "ACCEPTED",
                null,
                null,
                null,
                "2026-12-05T08:35:00Z",
                ADMIN_ID,
                "李华",
                REPORT_ID,
                "2026-12-05T08:30:00Z",
                1L,
                0L,
                1L);
    }
}
