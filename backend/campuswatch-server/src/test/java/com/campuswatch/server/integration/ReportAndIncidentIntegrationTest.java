package com.campuswatch.server.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * End-to-end PostgreSQL + Flyway V5 integration tests for S04:
 * - Two reporters reporting the same flood -> 2 reports, 1 merged incident, isolated personal progress & attachment privacy
 * - Incomplete suspected-fire report without warning or photo -> NEEDS_INFO -> supplement -> ACCEPTED with unset risk; plus DECLINE counterexample
 * - Cross-campus reporting by West student to East campus; West admin blocked from cross-campus query/review
 * - Duplicate acceptance rejection (409), primary warning verification preserving original sourceDeliveryId,
 *   stale risk confirmation rejection after version bump (409 STALE_CONFIRMATION), and append-only grading & re-grading records.
 */
@AutoConfigureMockMvc
class ReportAndIncidentIntegrationTest extends AbstractPostgresIntegrationTest {

    private static final String EAST_ID = "11111111-1111-4111-8111-000000000001";
    private static final String WEST_ID = "11111111-1111-4111-8111-000000000002";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void twoFloodReportsMergeIntoOneIncidentWithPrivateAttachmentsAndConfirmedRiskRegrading()
            throws Exception {
        assertFlywayMigrationApplied("5");
        String runTag = java.util.UUID.randomUUID().toString().substring(0, 8);

        String eastAdminToken = signIn("admin.east");
        String allAdminToken = signIn("admin.all");
        String westAdminToken = signIn("admin.west");
        String studentEast1Token = signIn("student.east1");
        String studentEast2Token = signIn("student.east2");
        String responderEast1Token = signIn("responder.east1");

        // 1. Publish an East storm warning (A雨 baseline)
        WarningFixture warning = publishEastWarning(eastAdminToken, "s04-rain-warn-" + runTag);

        // 2. Student 1 uploads a REPORT_ATTACHMENT image (PNG magic bytes) and reports from warning delivery
        byte[] pngBytes =
                new byte[] {
                    (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D
                };
        MockMultipartFile photo =
                new MockMultipartFile("file", "east-gate-flood.png", "image/png", pngBytes);
        MvcResult uploadRes =
                mockMvc.perform(
                                multipart("/api/v1/files")
                                        .file(photo)
                                        .param("purpose", "REPORT_ATTACHMENT")
                                        .header("Authorization", "Bearer " + studentEast1Token))
                        .andExpect(status().isCreated())
                        .andReturn();
        String fileId =
                objectMapper.readTree(uploadRes.getResponse().getContentAsString()).path("fileId").asText();

        MvcResult report1Res =
                mockMvc.perform(
                                post("/api/v1/reports")
                                        .header("Authorization", "Bearer " + studentEast1Token)
                                        .header("Idempotency-Key", "s04-r1-" + runTag)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "occurredCampusId": "%s",
                                                  "location": "东校区东门地下通道北侧入口",
                                                  "description": "强降雨导致地下通道积水漫过排水沟，水深约30厘米。",
                                                  "sourceDeliveryId": "%s",
                                                  "attachmentIds": ["%s"]
                                                }
                                                """
                                                        .formatted(EAST_ID, warning.deliveryId(), fileId)))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.reviewStatus").value("PENDING_REVIEW"))
                        .andExpect(jsonPath("$.sourceDelivery.deliveryId").value(warning.deliveryId()))
                        .andExpect(jsonPath("$.attachments", hasSize(1)))
                        .andReturn();
        JsonNode r1Json = objectMapper.readTree(report1Res.getResponse().getContentAsString());
        String report1Id = r1Json.path("reportId").asText();
        String report1SubmittedAt = r1Json.path("submittedAt").asText();

        // Idempotent replay with same key returns 200 OK and exact same reportId
        mockMvc.perform(
                        post("/api/v1/reports")
                                .header("Authorization", "Bearer " + studentEast1Token)
                                .header("Idempotency-Key", "s04-r1-" + runTag)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "occurredCampusId": "%s",
                                          "location": "东校区东门地下通道北侧入口",
                                          "description": "强降雨导致地下通道积水漫过排水沟，水深约30厘米。",
                                          "sourceDeliveryId": "%s",
                                          "attachmentIds": ["%s"]
                                        }
                                        """
                                                .formatted(EAST_ID, warning.deliveryId(), fileId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reportId").value(report1Id));

        // 3. Student 2 independently reports the same flood location (no photo)
        MvcResult report2Res =
                mockMvc.perform(
                                post("/api/v1/reports")
                                        .header("Authorization", "Bearer " + studentEast2Token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "occurredCampusId": "%s",
                                                  "location": "东门地下通道入口",
                                                  "description": "同样看到东门地下通道严重积水，多名师生绕行困难。"
                                                }
                                                """
                                                        .formatted(EAST_ID)))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.attachments", hasSize(0)))
                        .andReturn();
        String report2Id =
                objectMapper.readTree(report2Res.getResponse().getContentAsString()).path("reportId").asText();

        // 4. East admin accepts Report 1 into a new incident (adopting source warning, risk unset)
        MvcResult accept1Res =
                mockMvc.perform(
                                post("/api/v1/reports/{id}/reviews", report1Id)
                                        .header("Authorization", "Bearer " + eastAdminToken)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "decision": "ACCEPT_NEW_INCIDENT",
                                                  "expectedVersion": 1,
                                                  "adoptSourceWarning": true,
                                                  "reason": "核实东门地下通道积水，开立事件受理"
                                                }
                                                """))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.report.reviewStatus").value("ACCEPTED"))
                        .andExpect(jsonPath("$.incident.phase").value("ACCEPTED"))
                        .andExpect(jsonPath("$.incident.currentRisk").value(nullValue()))
                        .andExpect(jsonPath("$.incident.primaryWarningId").value(warning.noticeId()))
                        .andExpect(jsonPath("$.incident.reportCount").value(1))
                        .andReturn();
        String incidentId =
                objectMapper
                        .readTree(accept1Res.getResponse().getContentAsString())
                        .path("incident")
                        .path("incidentId")
                        .asText();

        // Duplicate acceptance on already ACCEPTED Report 1 -> 409 VERSION_CONFLICT
        mockMvc.perform(
                        post("/api/v1/reports/{id}/reviews", report1Id)
                                .header("Authorization", "Bearer " + eastAdminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "decision": "ACCEPT_NEW_INCIDENT",
                                          "expectedVersion": 2,
                                          "reason": "重复受理测试"
                                        }
                                        """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));

        // 5. East admin merges Report 2 into the same Incident -> 2 reports, 1 incident, firstReportedAt preserved
        mockMvc.perform(
                        post("/api/v1/reports/{id}/reviews", report2Id)
                                .header("Authorization", "Bearer " + eastAdminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "decision": "MERGE_INTO_INCIDENT",
                                          "expectedVersion": 1,
                                          "targetIncidentId": "%s",
                                          "reason": "与首报指向同一处积水，归并至同一事件"
                                        }
                                        """
                                                .formatted(incidentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incident.incidentId").value(incidentId))
                .andExpect(jsonPath("$.incident.reportCount").value(2))
                .andExpect(jsonPath("$.incident.firstReportedAt").value(report1SubmittedAt))
                .andExpect(jsonPath("$.incident.version").value(2));

        // 6. Privacy & isolation checks:
        // Each student sees own progress, CANNOT view other's report or download other's attachment
        mockMvc.perform(
                        get("/api/v1/reports/{id}/progress", report1Id)
                                .header("Authorization", "Bearer " + studentEast1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.linkedIncident.incidentId").value(incidentId))
                .andExpect(jsonPath("$.linkedIncident.riskDecided").value(false));

        mockMvc.perform(
                        get("/api/v1/reports/{id}/progress", report2Id)
                                .header("Authorization", "Bearer " + studentEast2Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.linkedIncident.incidentId").value(incidentId));

        mockMvc.perform(
                        get("/api/v1/reports/{id}", report1Id)
                                .header("Authorization", "Bearer " + studentEast2Token))
                .andExpect(status().isNotFound());

        mockMvc.perform(
                        get("/api/v1/files/{id}", fileId)
                                .header("Authorization", "Bearer " + studentEast2Token))
                .andExpect(status().isNotFound());

        mockMvc.perform(
                        get("/api/v1/files/{id}", fileId)
                                .header("Authorization", "Bearer " + westAdminToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(
                        get("/api/v1/files/{id}", fileId)
                                .header("Authorization", "Bearer " + responderEast1Token))
                .andExpect(status().isNotFound());

        // East admin CAN download Student 1's report attachment
        mockMvc.perform(
                        get("/api/v1/files/{id}", fileId)
                                .header("Authorization", "Bearer " + eastAdminToken))
                .andExpect(status().isOk());

        // Responder blocked from incident/report lists (403)
        mockMvc.perform(
                        get("/api/v1/incidents")
                                .header("Authorization", "Bearer " + responderEast1Token))
                .andExpect(status().isForbidden());

        // 7. Create & confirm SET_RISK_LEVEL at version 2, then bump version via primary-warning clear -> stale!
        String staleConfId =
                createAndConfirmRiskDraft(
                        eastAdminToken, incidentId, 2L, "MEDIUM", "初始核实积水", "拟定中风险");

        // Clearing primary warning bumps incident version 2 -> 3, while preserving Report 1's sourceDeliveryId
        mockMvc.perform(
                        put("/api/v1/incidents/{id}/primary-warning", incidentId)
                                .header("Authorization", "Bearer " + eastAdminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "primaryWarningId": null,
                                          "expectedVersion": 2,
                                          "reason": "先暂缓挂接主预警以复核"
                                        }
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(3))
                .andExpect(jsonPath("$.primaryWarning").value(nullValue()))
                .andExpect(jsonPath("$.linkedReports[0].sourceDeliveryId").value(warning.deliveryId()));

        // Stale confirmation must be rejected with 409 STALE_CONFIRMATION, zero risk_decision rows added
        mockMvc.perform(
                        post("/api/v1/incidents/{id}/risk-decisions", incidentId)
                                .header("Authorization", "Bearer " + eastAdminToken)
                                .header("Idempotency-Key", "risk-stale-" + runTag)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "confirmationId": "%s",
                                          "expectedIncidentVersion": 2
                                        }
                                        """
                                                .formatted(staleConfId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_CONFIRMATION"));

        mockMvc.perform(
                        get("/api/v1/confirmations/{id}", staleConfId)
                                .header("Authorization", "Bearer " + eastAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("STALE"))
                .andExpect(jsonPath("$.staleReasons", hasItem("TARGET_VERSION_CHANGED")));

        Integer decisionCountAfterStale =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM risk_decision WHERE incident_id = ?::uuid",
                        Integer.class,
                        incidentId);
        assertThat(decisionCountAfterStale).isZero();

        // 8. Re-confirm at version 3 -> execute initial grading (null -> MEDIUM), replay returns 200
        String confMedium =
                createAndConfirmRiskDraft(
                        eastAdminToken, incidentId, 3L, "MEDIUM", "两份上报核实通道积水30cm", "初次人工定为中风险");

        mockMvc.perform(
                        post("/api/v1/incidents/{id}/risk-decisions", incidentId)
                                .header("Authorization", "Bearer " + eastAdminToken)
                                .header("Idempotency-Key", "risk-medium-" + runTag)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "confirmationId": "%s",
                                          "expectedIncidentVersion": 3
                                        }
                                        """
                                                .formatted(confMedium)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.replayed").value(false))
                .andExpect(jsonPath("$.decision.previousRisk").value(nullValue()))
                .andExpect(jsonPath("$.decision.newRisk").value("MEDIUM"))
                .andExpect(jsonPath("$.incident.currentRisk").value("MEDIUM"))
                .andExpect(jsonPath("$.incident.version").value(4));

        mockMvc.perform(
                        post("/api/v1/incidents/{id}/risk-decisions", incidentId)
                                .header("Authorization", "Bearer " + eastAdminToken)
                                .header("Idempotency-Key", "risk-medium-" + runTag)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "confirmationId": "%s",
                                          "expectedIncidentVersion": 3
                                        }
                                        """
                                                .formatted(confMedium)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true));

        // 9. Subsequent re-grading by admin.all at version 4 (MEDIUM -> HIGH) appends 2nd decision
        String confHigh =
                createAndConfirmRiskDraft(
                        allAdminToken, incidentId, 4L, "HIGH", "降雨持续且通道内水位升至45cm", "影响主干道安全，调级为高风险");

        mockMvc.perform(
                        post("/api/v1/incidents/{id}/risk-decisions", incidentId)
                                .header("Authorization", "Bearer " + allAdminToken)
                                .header("Idempotency-Key", "risk-high-" + runTag)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "confirmationId": "%s",
                                          "expectedIncidentVersion": 4
                                        }
                                        """
                                                .formatted(confHigh)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.decision.previousRisk").value("MEDIUM"))
                .andExpect(jsonPath("$.decision.newRisk").value("HIGH"))
                .andExpect(jsonPath("$.incident.currentRisk").value("HIGH"))
                .andExpect(jsonPath("$.incident.version").value(5));

        // Incident detail contains 2 linked reports & 2 append-only risk decisions with distinct admins & confirmations
        mockMvc.perform(
                        get("/api/v1/incidents/{id}", incidentId)
                                .header("Authorization", "Bearer " + allAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.linkedReports", hasSize(2)))
                .andExpect(jsonPath("$.riskDecisions", hasSize(2)))
                .andExpect(jsonPath("$.riskDecisions[0].newRisk").value("MEDIUM"))
                .andExpect(jsonPath("$.riskDecisions[0].confirmationId").value(confMedium))
                .andExpect(jsonPath("$.riskDecisions[1].previousRisk").value("MEDIUM"))
                .andExpect(jsonPath("$.riskDecisions[1].newRisk").value("HIGH"))
                .andExpect(jsonPath("$.riskDecisions[1].confirmationId").value(confHigh));
    }

    @Test
    void suspectedFirePhotoFreeIntakeAndCrossCampusReportingAndDeclineCounterexample()
            throws Exception {
        String eastAdminToken = signIn("admin.east");
        String westAdminToken = signIn("admin.west");
        String studentWest1Token = signIn("student.west1");

        // 1. Cross-campus suspected-fire report (A火 fixture: West student reports East building, NO warning, NO photo)
        MvcResult fireRes =
                mockMvc.perform(
                                post("/api/v1/reports")
                                        .header("Authorization", "Bearer " + studentWest1Token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "occurredCampusId": "%s",
                                                  "location": "东校区第三教学楼三层东侧走廊",
                                                  "description": "闻到明显焦糊味并看到轻微白烟，尚无法确认明火位置，未拍照片。"
                                                }
                                                """
                                                        .formatted(EAST_ID)))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.occurredCampusCode").value("EAST"))
                        .andExpect(jsonPath("$.attachments", hasSize(0)))
                        .andReturn();
        String fireReportId =
                objectMapper.readTree(fireRes.getResponse().getContentAsString()).path("reportId").asText();

        // 2. West admin CANNOT list East reports (403) or view/review East report (404)
        mockMvc.perform(
                        get("/api/v1/reports")
                                .param("campusId", EAST_ID)
                                .header("Authorization", "Bearer " + westAdminToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(
                        get("/api/v1/reports/{id}", fireReportId)
                                .header("Authorization", "Bearer " + westAdminToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(
                        post("/api/v1/reports/{id}/reviews", fireReportId)
                                .header("Authorization", "Bearer " + westAdminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "decision": "ACCEPT_NEW_INCIDENT",
                                          "expectedVersion": 1,
                                          "reason": "越校审核应被拒绝"
                                        }
                                        """))
                .andExpect(status().isNotFound());

        // 3. East admin requests more info -> NEEDS_INFO -> reporter supplements -> PENDING_REVIEW -> accepted unset risk
        mockMvc.perform(
                        post("/api/v1/reports/{id}/reviews", fireReportId)
                                .header("Authorization", "Bearer " + eastAdminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "decision": "REQUEST_INFO",
                                          "expectedVersion": 1,
                                          "reason": "请补充靠近哪间教室以及楼道烟感是否报警"
                                        }
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.report.reviewStatus").value("NEEDS_INFO"))
                .andExpect(jsonPath("$.incident").value(nullValue()));

        mockMvc.perform(
                        post("/api/v1/reports/{id}/supplements", fireReportId)
                                .header("Authorization", "Bearer " + studentWest1Token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "content": "靠近308教室门口配电箱位置，目前楼道烟感尚未响铃。"
                                        }
                                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reviewStatus").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.supplements", hasSize(1)))
                .andExpect(jsonPath("$.version").value(3));

        mockMvc.perform(
                        post("/api/v1/reports/{id}/reviews", fireReportId)
                                .header("Authorization", "Bearer " + eastAdminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "decision": "ACCEPT_NEW_INCIDENT",
                                          "expectedVersion": 3,
                                          "reason": "疑似火情无照片先行受理核查，暂待定级"
                                        }
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.report.reviewStatus").value("ACCEPTED"))
                .andExpect(jsonPath("$.incident.phase").value("ACCEPTED"))
                .andExpect(jsonPath("$.incident.currentRisk").value(nullValue()));

        // 4. Decline counterexample: creates 0 incidents and rejects subsequent supplements (409)
        MvcResult declineReportRes =
                mockMvc.perform(
                                post("/api/v1/reports")
                                        .header("Authorization", "Bearer " + studentWest1Token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "occurredCampusId": "%s",
                                                  "location": "西校区图书馆门口",
                                                  "description": "测试误报演练条目"
                                                }
                                                """
                                                        .formatted(WEST_ID)))
                        .andExpect(status().isCreated())
                        .andReturn();
        String declineReportId =
                objectMapper
                        .readTree(declineReportRes.getResponse().getContentAsString())
                        .path("reportId")
                        .asText();

        mockMvc.perform(
                        post("/api/v1/reports/{id}/reviews", declineReportId)
                                .header("Authorization", "Bearer " + westAdminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "decision": "DECLINE",
                                          "expectedVersion": 1,
                                          "reason": "经核实为测试误报，不予受理"
                                        }
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.report.reviewStatus").value("DECLINED"))
                .andExpect(jsonPath("$.incident").value(nullValue()));

        mockMvc.perform(
                        post("/api/v1/reports/{id}/supplements", declineReportId)
                                .header("Authorization", "Bearer " + studentWest1Token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"content": "尝试向已不予受理上报补充"}
                                        """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
    }

    private record WarningFixture(String noticeId, String deliveryId) {}

    private WarningFixture publishEastWarning(String eastAdminToken, String key) throws Exception {
        MvcResult draftRes =
                mockMvc.perform(
                                post("/api/v1/action-drafts")
                                        .header("Authorization", "Bearer " + eastAdminToken)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "actionType": "PUBLISH_NOTICE",
                                                  "editReason": "S04 暴雨预警基线",
                                                  "payload": {
                                                    "noticeKind": "WARNING",
                                                    "deliveryKind": "INITIAL",
                                                    "title": "东校区暴雨黄色预警（S04联调）",
                                                    "body": "东门地下通道易积水，发现积水请从本预警直接上报。",
                                                    "campusIds": ["%s"],
                                                    "targetRoles": ["STUDENT_STAFF"],
                                                    "needsAck": true
                                                  }
                                                }
                                                """
                                                        .formatted(EAST_ID)))
                        .andExpect(status().isCreated())
                        .andReturn();
        JsonNode draftJson = objectMapper.readTree(draftRes.getResponse().getContentAsString());
        String draftId = draftJson.path("draftId").asText();
        String noticeId = draftJson.path("targetRef").asText();
        String audDigest = draftJson.path("audiencePreview").path("audienceDigest").asText();

        MvcResult confRes =
                mockMvc.perform(
                                post("/api/v1/action-drafts/{id}/confirmations", draftId)
                                        .header("Authorization", "Bearer " + eastAdminToken)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "revisionNo": 1,
                                                  "expectedTargetVersion": 0,
                                                  "reviewedAudienceDigest": "%s"
                                                }
                                                """
                                                        .formatted(audDigest)))
                        .andExpect(status().isCreated())
                        .andReturn();
        String confId =
                objectMapper
                        .readTree(confRes.getResponse().getContentAsString())
                        .path("confirmationId")
                        .asText();

        MvcResult pubRes =
                mockMvc.perform(
                                post("/api/v1/notices/{id}/deliveries", noticeId)
                                        .header("Authorization", "Bearer " + eastAdminToken)
                                        .header("Idempotency-Key", key)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "deliveryKind": "INITIAL",
                                                  "confirmationId": "%s",
                                                  "expectedNoticeVersion": 0
                                                }
                                                """
                                                        .formatted(confId)))
                        .andExpect(status().isCreated())
                        .andReturn();
        String deliveryId =
                objectMapper
                        .readTree(pubRes.getResponse().getContentAsString())
                        .path("delivery")
                        .path("deliveryId")
                        .asText();
        return new WarningFixture(noticeId, deliveryId);
    }

    private String createAndConfirmRiskDraft(
            String adminToken,
            String incidentId,
            long expectedVersion,
            String newRisk,
            String facts,
            String reason)
            throws Exception {
        MvcResult draftRes =
                mockMvc.perform(
                                post("/api/v1/action-drafts")
                                        .header("Authorization", "Bearer " + adminToken)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "actionType": "SET_RISK_LEVEL",
                                                  "targetRef": "%s",
                                                  "editReason": "人工拟定风险等级",
                                                  "payload": {
                                                    "newRisk": "%s",
                                                    "facts": "%s",
                                                    "basisRefs": [
                                                      {
                                                        "clauseKey": "ART-2",
                                                        "locator": "第2章 > 第2条",
                                                        "edition": "2026.1",
                                                        "sourceTitle": "东校区暴雨防汛应急预案",
                                                        "note": "依据现场核实深度判定"
                                                      }
                                                    ],
                                                    "reason": "%s"
                                                  }
                                                }
                                                """
                                                        .formatted(incidentId, newRisk, facts, reason)))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.actionType").value("SET_RISK_LEVEL"))
                        .andReturn();
        String draftId =
                objectMapper
                        .readTree(draftRes.getResponse().getContentAsString())
                        .path("draftId")
                        .asText();

        MvcResult confRes =
                mockMvc.perform(
                                post("/api/v1/action-drafts/{id}/confirmations", draftId)
                                        .header("Authorization", "Bearer " + adminToken)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "revisionNo": 1,
                                                  "expectedTargetVersion": %d
                                                }
                                                """
                                                        .formatted(expectedVersion)))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.status").value("PENDING"))
                        .andReturn();
        return objectMapper
                .readTree(confRes.getResponse().getContentAsString())
                .path("confirmationId")
                .asText();
    }

    private String signIn(String login) throws Exception {
        MvcResult result =
                mockMvc.perform(
                                post("/api/v1/auth/sessions")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {"login":"%s","password":"campuswatch-demo"}
                                                """
                                                        .formatted(login)
                                                        .getBytes(StandardCharsets.UTF_8)))
                        .andExpect(status().isCreated())
                        .andReturn();
        return objectMapper
                .readTree(result.getResponse().getContentAsString())
                .path("accessToken")
                .asText();
    }
}
