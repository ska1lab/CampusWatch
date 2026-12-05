package com.campuswatch.server.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campuswatch.framework.common.testing.ConcurrencyRaceRunner;
import java.util.List;
import java.util.UUID;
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
 * End-to-end PostgreSQL + Flyway V8 integration tests for S07 (Issue #13):
 * 1. Storm Flood Scenario (P0 main): 1 warning -> 2 reports -> 1 incident -> risk grading ->
 *    2 required tasks -> REASSIGN (old assignee gets 404) -> feedback + attachment download auth ->
 *    REJECT -> re-submit -> ACCEPT (closure blocked at 1/2) -> REPLACE (blocked until replacement accepted) ->
 *    both accepted -> manual NORMAL closure + idempotent replay + timeline verification
 * 2. Suspected Fire Scenario (P0 secondary): 1 report (no warning, no photo) -> 1 ungraded incident ->
 *    VERIFICATION_EVIDENCE upload -> ZERO_TASK manual closure -> 0 tasks, 1 closure, attachment visibility
 * 3. Optional task cancellation & required task CANCEL_AND_WAIVE:
 *    - Spoofing CANCEL_TASK credential for CANCEL_AND_WAIVE -> 409 STALE_CONFIRMATION, both rows unchanged
 *    - Missing waiverReason -> 422 VALIDATION_ERROR, both rows unchanged
 *    - Valid CANCEL_AND_WAIVE writes same confirmationId to task & requirement, 2 audit facts, 1 command_receipt
 * 4. Concurrency races (two campuses / two concurrent requests):
 *    - Review (ACCEPT) vs Cancellation (CANCEL_TASK) on same SUBMITTED task -> 1 succeeds, 1 gets 409
 *    - Incident Closure vs New Task Dispatch on same incident -> 1 succeeds, 1 gets 409, no open task on CLOSED
 */
@AutoConfigureMockMvc
class FeedbackReviewClosureIntegrationTest extends AbstractPostgresIntegrationTest {

    private static final String EAST_ID = "11111111-1111-4111-8111-000000000001";
    private static final String WEST_ID = "11111111-1111-4111-8111-000000000002";
    private static final String RESP_EAST1_ID = "22222222-2222-4222-8222-000000000007";
    private static final String RESP_EAST2_ID = "22222222-2222-4222-8222-000000000008";
    private static final String RESP_WEST1_ID = "22222222-2222-4222-8222-000000000009";
    private static final byte[] PNG_BYTES =
            new byte[] {
                (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D
            };

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @Test
    void stormFloodAndSuspectedFireDualScenarioEndToEndClosureAndTimeline() throws Exception {
        assertFlywayMigrationApplied("8");
        String tag = UUID.randomUUID().toString().substring(0, 8);

        String eastAdmin = signIn("admin.east");
        String westAdmin = signIn("admin.west");
        String studentEast1 = signIn("student.east1");
        String studentEast2 = signIn("student.east2");
        String respEast1 = signIn("responder.east1");
        String respEast2 = signIn("responder.east2");

        // ===== SCENARIO 1: STORM FLOOD (1 warning, 2 reports, 1 incident, 2 required tasks, 1 closure) =====
        String warningDeliveryId = publishEastStormWarning(eastAdmin, tag);
        String r1 =
                createReport(
                        studentEast1,
                        EAST_ID,
                        "东校区东门地下通道北侧入口",
                        "强降雨导致东门通道积水过脚踝，请求警戒封控。",
                        warningDeliveryId,
                        "s07-rain-r1-" + tag);
        String r2 =
                createReport(
                        studentEast2,
                        EAST_ID,
                        "东校区东门地下通道南侧台阶",
                        "排水口被杂物堵塞，急需移动水泵抽排。",
                        warningDeliveryId,
                        "s07-rain-r2-" + tag);

        String rainIncidentId = acceptNewIncident(eastAdmin, r1, true, "s07-rain-acc-" + tag);
        mergeReportIntoIncident(eastAdmin, r2, rainIncidentId, "s07-rain-merge-" + tag);
        long vAfterRisk = gradeIncident(eastAdmin, rainIncidentId, "HIGH", "s07-rain-risk-" + tag);

        // Dispatch 2 required tasks
        JsonNode dispatch1 =
                dispatchTasksBatch(
                        eastAdmin,
                        rainIncidentId,
                        vAfterRisk,
                        """
                        {
                          "note": "暴雨积水两项必办任务派发",
                          "items": [
                            {
                              "itemId": "rain-1",
                              "mode": "NEW",
                              "title": "东门通道警戒封控与绕行引导",
                              "requirementDescription": "完成东门通道警戒封控与绕行引导",
                              "required": true,
                              "assigneeId": "%s",
                              "acceptanceCriteria": "拉设警戒线并回传现场照片"
                            },
                            {
                              "itemId": "rain-2",
                              "mode": "NEW",
                              "title": "东门通道移动水泵清淤抽排",
                              "requirementDescription": "完成东门通道积水抽排与清淤",
                              "required": true,
                              "assigneeId": "%s",
                              "acceptanceCriteria": "通道积水排清并回传确认说明"
                            }
                          ]
                        }
                        """
                                .formatted(RESP_EAST1_ID, RESP_EAST2_ID),
                        List.of("rain-1", "rain-2"),
                        "s07-rain-disp1-" + tag);

        String task1Id = dispatch1.path("tasks").get(0).path("taskId").asText();
        String task2Id = dispatch1.path("tasks").get(1).path("taskId").asText();
        String req2Id = dispatch1.path("tasks").get(1).path("requirementId").asText();
        long incVersion = dispatch1.path("incidentVersion").asLong();

        // Test REASSIGN on task1: reassign from respEast1 to respEast2
        JsonNode reassignResp =
                dispatchTasksBatch(
                        eastAdmin,
                        rainIncidentId,
                        incVersion,
                        """
                        {
                          "note": "临时改派任务1给孙伟先期到场",
                          "items": [
                            {
                              "itemId": "reassign-1",
                              "mode": "REASSIGN",
                              "targetTaskId": "%s",
                              "expectedTaskVersion": 1,
                              "reason": "原负责人正在搬运水泵，改派就近人员优先封控",
                              "title": "东门通道警戒封控与绕行引导（改派）",
                              "assigneeId": "%s",
                              "acceptanceCriteria": "拉设警戒线并回传现场照片"
                            }
                          ]
                        }
                        """
                                .formatted(task1Id, RESP_EAST2_ID),
                        List.of("reassign-1"),
                        "s07-rain-reassign-" + tag);
        incVersion = reassignResp.path("incidentVersion").asLong();

        // Old assignee (respEast1) loses write permission on task1 -> 404
        mockMvc.perform(
                        post("/api/v1/tasks/{taskId}/feedback", task1Id)
                                .header("Authorization", "Bearer " + respEast1)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "kind": "PROGRESS",
                                          "content": "旧负责人误提交进度",
                                          "expectedTaskVersion": 2,
                                          "attachmentIds": []
                                        }
                                        """))
                .andExpect(status().isNotFound());

        // New assignee (respEast2) uploads FEEDBACK_ATTACHMENT, submits PROGRESS -> FINAL_RESULT -> admin REJECT -> resubmit -> ACCEPT
        String fbFileId = uploadFile(respEast2, "FEEDBACK_ATTACHMENT", "site-barrier.png");

        mockMvc.perform(
                        post("/api/v1/tasks/{taskId}/feedback", task1Id)
                                .header("Authorization", "Bearer " + respEast2)
                                .header("Idempotency-Key", "s07-t1-prog-" + tag)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "kind": "PROGRESS",
                                          "content": "已到达东门北侧并开始拉设警戒线",
                                          "expectedTaskVersion": 2,
                                          "attachmentIds": []
                                        }
                                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.task.status").value("IN_PROGRESS"));

        MvcResult t1Submit1 =
                mockMvc.perform(
                                post("/api/v1/tasks/{taskId}/feedback", task1Id)
                                        .header("Authorization", "Bearer " + respEast2)
                                        .header("Idempotency-Key", "s07-t1-fin1-" + tag)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "kind": "FINAL_RESULT",
                                                  "content": "已拉设警戒线",
                                                  "expectedTaskVersion": 3,
                                                  "attachmentIds": ["%s"]
                                                }
                                                """
                                                        .formatted(fbFileId)))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.task.status").value("SUBMITTED"))
                        .andReturn();
        String fb1Id =
                objectMapper
                        .readTree(t1Submit1.getResponse().getContentAsString())
                        .path("feedback")
                        .path("feedbackId")
                        .asText();

        // Feedback attachment download authorization: eastAdmin allowed, westAdmin 404, student 404
        mockMvc.perform(
                        get("/api/v1/files/{fileId}", fbFileId)
                                .header("Authorization", "Bearer " + eastAdmin))
                .andExpect(status().isOk());
        mockMvc.perform(
                        get("/api/v1/files/{fileId}", fbFileId)
                                .header("Authorization", "Bearer " + westAdmin))
                .andExpect(status().isNotFound());
        mockMvc.perform(
                        get("/api/v1/files/{fileId}", fbFileId)
                                .header("Authorization", "Bearer " + studentEast1))
                .andExpect(status().isNotFound());

        // Admin rejects first submission -> back to IN_PROGRESS
        mockMvc.perform(
                        post("/api/v1/tasks/{taskId}/reviews", task1Id)
                                .header("Authorization", "Bearer " + eastAdmin)
                                .header("Idempotency-Key", "s07-t1-rej-" + tag)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "feedbackId": "%s",
                                          "result": "REJECT",
                                          "reason": "请补充北门绕行指引牌现场核验说明",
                                          "expectedTaskVersion": 4
                                        }
                                        """
                                                .formatted(fb1Id)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.task.status").value("IN_PROGRESS"));

        // Responder submits second FINAL_RESULT -> admin accepts
        MvcResult t1Submit2 =
                mockMvc.perform(
                                post("/api/v1/tasks/{taskId}/feedback", task1Id)
                                        .header("Authorization", "Bearer " + respEast2)
                                        .header("Idempotency-Key", "s07-t1-fin2-" + tag)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "kind": "FINAL_RESULT",
                                                  "content": "已补充北门绕行指引牌并确认双向通行安全",
                                                  "expectedTaskVersion": 5,
                                                  "attachmentIds": []
                                                }
                                                """))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.task.status").value("SUBMITTED"))
                        .andReturn();
        String fb2Id =
                objectMapper
                        .readTree(t1Submit2.getResponse().getContentAsString())
                        .path("feedback")
                        .path("feedbackId")
                        .asText();

        mockMvc.perform(
                        post("/api/v1/tasks/{taskId}/reviews", task1Id)
                                .header("Authorization", "Bearer " + eastAdmin)
                                .header("Idempotency-Key", "s07-t1-acc-" + tag)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "feedbackId": "%s",
                                          "result": "ACCEPT",
                                          "reason": "警戒与绕行引导符合预案要求",
                                          "expectedTaskVersion": 6
                                        }
                                        """
                                                .formatted(fb2Id)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.task.status").value("ACCEPTED"));

        // Only 1 of 2 tasks accepted -> attempting to confirm NORMAL closure MUST fail with 409 CLOSURE_PRECONDITION_FAILED
        String prematureCloseDraftId =
                createActionDraft(
                        eastAdmin,
                        "CLOSE_INCIDENT",
                        rainIncidentId,
                        """
                        {
                          "mode": "NORMAL",
                          "conclusion": "尝试提前结案",
                          "verifiedEvidenceRefs": [],
                          "attachmentIds": []
                        }
                        """,
                        "s07-premature-close-" + tag);
        mockMvc.perform(
                        post("/api/v1/action-drafts/{id}/confirmations", prematureCloseDraftId)
                                .header("Authorization", "Bearer " + eastAdmin)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "revisionNo": 1,
                                          "expectedTargetVersion": %d
                                        }
                                        """
                                                .formatted(incVersion)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CLOSURE_PRECONDITION_FAILED"));

        // REPLACE task2 (same requirement req2Id) -> old task2 CANCELLED, replacement task3 ASSIGNED to respEast1
        JsonNode replaceResp =
                dispatchTasksBatch(
                        eastAdmin,
                        rainIncidentId,
                        incVersion,
                        """
                        {
                          "note": "原抽排任务改由赵强接替执行",
                          "items": [
                            {
                              "itemId": "replace-2",
                              "mode": "REPLACE",
                              "targetTaskId": "%s",
                              "expectedTaskVersion": 1,
                              "reason": "原负责人已执行警戒任务，撤销旧任务并由赵强接替抽排必办事项",
                              "title": "东门通道移动水泵清淤抽排（接替）",
                              "assigneeId": "%s",
                              "acceptanceCriteria": "通道积水排清且排水口畅通"
                            }
                          ]
                        }
                        """
                                .formatted(task2Id, RESP_EAST1_ID),
                        List.of("replace-2"),
                        "s07-rain-replace-" + tag);
        incVersion = replaceResp.path("incidentVersion").asLong();
        String task3Id = replaceResp.path("tasks").get(0).path("taskId").asText();
        assertThat(replaceResp.path("tasks").get(0).path("requirementId").asText()).isEqualTo(req2Id);
        assertThat(replaceResp.path("tasks").get(0).path("replacesTaskId").asText()).isEqualTo(task2Id);

        // Before replacement task3 is accepted, closure is STILL blocked
        mockMvc.perform(
                        post("/api/v1/action-drafts/{id}/confirmations", prematureCloseDraftId)
                                .header("Authorization", "Bearer " + eastAdmin)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "revisionNo": 1,
                                          "expectedTargetVersion": %d
                                        }
                                        """
                                                .formatted(incVersion)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CLOSURE_PRECONDITION_FAILED"));

        // Complete & accept replacement task3
        MvcResult t3Submit =
                mockMvc.perform(
                                post("/api/v1/tasks/{taskId}/feedback", task3Id)
                                        .header("Authorization", "Bearer " + respEast1)
                                        .header("Idempotency-Key", "s07-t3-fin-" + tag)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "kind": "FINAL_RESULT",
                                                  "content": "移动水泵抽排完成，东门地下通道积水已排清、排水口畅通。",
                                                  "expectedTaskVersion": 1,
                                                  "attachmentIds": []
                                                }
                                                """))
                        .andExpect(status().isCreated())
                        .andReturn();
        String fb3Id =
                objectMapper
                        .readTree(t3Submit.getResponse().getContentAsString())
                        .path("feedback")
                        .path("feedbackId")
                        .asText();

        mockMvc.perform(
                        post("/api/v1/tasks/{taskId}/reviews", task3Id)
                                .header("Authorization", "Bearer " + eastAdmin)
                                .header("Idempotency-Key", "s07-t3-acc-" + tag)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "feedbackId": "%s",
                                          "result": "ACCEPT",
                                          "reason": "抽排验收通过",
                                          "expectedTaskVersion": 2
                                        }
                                        """
                                                .formatted(fb3Id)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.task.status").value("ACCEPTED"));

        // Incident does NOT auto-close; remains IN_PROGRESS until manual confirmed closure
        mockMvc.perform(
                        get("/api/v1/incidents/{id}", rainIncidentId)
                                .header("Authorization", "Bearer " + eastAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phase").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.closureReadiness.canCloseNormal").value(true))
                .andExpect(jsonPath("$.closureReadiness.canCloseZeroTask").value(false));

        // Confirm & execute NORMAL closure + replay
        String closeRainDraftId =
                createActionDraft(
                        eastAdmin,
                        "CLOSE_INCIDENT",
                        rainIncidentId,
                        """
                        {
                          "mode": "NORMAL",
                          "conclusion": "东门地下通道警戒与抽排两项必办事项均已验收通过，恢复安全通行，确认结案。",
                          "verifiedEvidenceRefs": [
                            {
                              "title": "东门通道复勘确认",
                              "summary": "警戒与抽排均验收通过，路面无积水",
                              "refType": "FIELD_VERIFICATION"
                            }
                          ],
                          "attachmentIds": []
                        }
                        """,
                        "s07-rain-close-draft-" + tag);
        String closeRainConfId =
                confirmActionDraft(eastAdmin, closeRainDraftId, 1, incVersion, List.of());

        MvcResult closeRainRes =
                mockMvc.perform(
                                post("/api/v1/incidents/{id}/closures", rainIncidentId)
                                        .header("Authorization", "Bearer " + eastAdmin)
                                        .header("Idempotency-Key", "s07-rain-close-exec-" + tag)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "confirmationId": "%s",
                                                  "expectedIncidentVersion": %d
                                                }
                                                """
                                                        .formatted(closeRainConfId, incVersion)))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.replayed").value(false))
                        .andExpect(jsonPath("$.closure.mode").value("NORMAL"))
                        .andExpect(jsonPath("$.incident.phase").value("CLOSED"))
                        .andReturn();
        String closeRainReceiptId =
                objectMapper
                        .readTree(closeRainRes.getResponse().getContentAsString())
                        .path("receiptId")
                        .asText();

        // Idempotent replay returns same receipt with 200 OK
        mockMvc.perform(
                        post("/api/v1/incidents/{id}/closures", rainIncidentId)
                                .header("Authorization", "Bearer " + eastAdmin)
                                .header("Idempotency-Key", "s07-rain-close-exec-" + tag)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "confirmationId": "%s",
                                          "expectedIncidentVersion": %d
                                        }
                                        """
                                                .formatted(closeRainConfId, incVersion)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true))
                .andExpect(jsonPath("$.receiptId").value(closeRainReceiptId));

        // Timeline verification & cross-campus 404
        mockMvc.perform(
                        get("/api/v1/incidents/{id}/timeline", rainIncidentId)
                                .header("Authorization", "Bearer " + eastAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phase").value("CLOSED"))
                .andExpect(jsonPath("$.total", greaterThanOrEqualTo(10)))
                .andExpect(jsonPath("$.items[?(@.kind=='INCIDENT_CLOSED')]", hasSize(1)));

        mockMvc.perform(
                        get("/api/v1/incidents/{id}/timeline", rainIncidentId)
                                .header("Authorization", "Bearer " + westAdmin))
                .andExpect(status().isNotFound());

        // ===== SCENARIO 2: SUSPECTED FIRE ZERO_TASK CLOSURE (1 report, 1 incident, 0 tasks, 1 closure) =====
        String fireReportId =
                createReport(
                        studentEast1,
                        EAST_ID,
                        "东校区教学楼三层东侧配电间外",
                        "楼道闻到轻微焦糊味并看到白烟，无现场照片。",
                        null,
                        "s07-fire-r1-" + tag);
        String fireIncidentId = acceptNewIncident(eastAdmin, fireReportId, false, "s07-fire-acc-" + tag);
        String evidenceFileId =
                uploadFile(eastAdmin, "VERIFICATION_EVIDENCE", "fire-verification.png");

        String closeFireDraftId =
                createActionDraft(
                        eastAdmin,
                        "CLOSE_INCIDENT",
                        fireIncidentId,
                        """
                        {
                          "mode": "ZERO_TASK",
                          "conclusion": "经消防值班员到场红外测温核查，系施工粉尘触发烟感误报，无明火无隐患。",
                          "noTaskReason": "核实未发现所报火情且无后续隐患，无需派发协同处置任务。",
                          "verifiedEvidenceRefs": [
                            {
                              "title": "教学楼三层配电间现场复核记录",
                              "summary": "配电柜温度正常、烟感已复位",
                              "refType": "FIELD_VERIFICATION"
                            }
                          ],
                          "attachmentIds": ["%s"]
                        }
                        """
                                .formatted(evidenceFileId),
                        "s07-fire-close-draft-" + tag);
        String closeFireConfId = confirmActionDraft(eastAdmin, closeFireDraftId, 1, 1L, List.of());

        mockMvc.perform(
                        post("/api/v1/incidents/{id}/closures", fireIncidentId)
                                .header("Authorization", "Bearer " + eastAdmin)
                                .header("Idempotency-Key", "s07-fire-close-exec-" + tag)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "confirmationId": "%s",
                                          "expectedIncidentVersion": 1
                                        }
                                        """
                                                .formatted(closeFireConfId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.closure.mode").value("ZERO_TASK"))
                .andExpect(jsonPath("$.incident.phase").value("CLOSED"));

        // Verify 0 tasks on fire incident & VERIFICATION_EVIDENCE download auth
        Long fireTaskCount =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM incident_task WHERE incident_id = ?::uuid",
                        Long.class,
                        fireIncidentId);
        assertThat(fireTaskCount).isZero();
        mockMvc.perform(
                        get("/api/v1/files/{fileId}", evidenceFileId)
                                .header("Authorization", "Bearer " + studentEast1))
                .andExpect(status().isNotFound());
        mockMvc.perform(
                        get("/api/v1/files/{fileId}", evidenceFileId)
                                .header("Authorization", "Bearer " + respEast1))
                .andExpect(status().isNotFound());
    }

    @Test
    void cancelOptionalTaskWaiveRequiredTaskSpoofingGuardsAndConcurrencyRaces() throws Exception {
        assertFlywayMigrationApplied("8");
        String tag = UUID.randomUUID().toString().substring(0, 8);

        String westAdmin = signIn("admin.west");
        String eastAdmin = signIn("admin.east");
        String studentWest = signIn("student.west1");
        String respWest = signIn("responder.west1");

        // Create West campus incident with 1 required task + 1 optional task
        String westReport =
                createReport(
                        studentWest,
                        WEST_ID,
                        "西校区图书馆广场东侧",
                        "强风吹倒宣传展板，存在通行隐患。",
                        null,
                        "s07-west-r-" + tag);
        String westIncidentId = acceptNewIncident(westAdmin, westReport, false, "s07-west-acc-" + tag);
        long westIncVersion = gradeIncident(westAdmin, westIncidentId, "MEDIUM", "s07-west-risk-" + tag);

        JsonNode westDispatch =
                dispatchTasksBatch(
                        westAdmin,
                        westIncidentId,
                        westIncVersion,
                        """
                        {
                          "note": "西校区展板处置（1必办+1可选）",
                          "items": [
                            {
                              "itemId": "west-req",
                              "mode": "NEW",
                              "title": "拆除倒伏展板并清理现场",
                              "requirementDescription": "必办：彻底清理倒伏展板",
                              "required": true,
                              "assigneeId": "%s",
                              "acceptanceCriteria": "现场恢复通行"
                            },
                            {
                              "itemId": "west-opt",
                              "mode": "NEW",
                              "title": "补充临时绕行提示牌",
                              "requirementDescription": "可选：周边提示牌巡检",
                              "required": false,
                              "assigneeId": "%s",
                              "acceptanceCriteria": "巡检确认"
                            }
                          ]
                        }
                        """
                                .formatted(RESP_WEST1_ID, RESP_WEST1_ID),
                        List.of("west-req", "west-opt"),
                        "s07-west-disp-" + tag);
        westIncVersion = westDispatch.path("incidentVersion").asLong();
        String reqTaskId = null;
        String reqId = null;
        String optTaskId = null;
        for (JsonNode t : westDispatch.path("tasks")) {
            if (t.path("required").asBoolean()) {
                reqTaskId = t.path("taskId").asText();
                reqId = t.path("requirementId").asText();
            } else {
                optTaskId = t.path("taskId").asText();
            }
        }
        assertThat(reqTaskId).isNotNull();
        assertThat(optTaskId).isNotNull();

        // Create & confirm a normal CANCEL_TASK credential for the OPTIONAL task
        String cancelOptDraftId =
                createActionDraft(
                        westAdmin,
                        "CANCEL_TASK",
                        optTaskId,
                        """
                        {
                          "incidentId": "%s",
                          "expectedIncidentVersion": %d,
                          "reason": "现场已清理完毕，不再需要额外提示牌"
                        }
                        """
                                .formatted(westIncidentId, westIncVersion),
                        "s07-west-cancel-opt-draft-" + tag);
        String cancelOptConfId = confirmActionDraft(westAdmin, cancelOptDraftId, 1, 1L, List.of());

        // 1. Spoofing test: attempt to use CANCEL_TASK credential for CANCEL_AND_WAIVE on required task -> 409 STALE_CONFIRMATION
        mockMvc.perform(
                        post("/api/v1/tasks/{taskId}/cancellations", reqTaskId)
                                .header("Authorization", "Bearer " + westAdmin)
                                .header("Idempotency-Key", "s07-spoof-" + tag)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "mode": "CANCEL_AND_WAIVE",
                                          "confirmationId": "%s",
                                          "expectedIncidentVersion": %d,
                                          "expectedTaskVersion": 1,
                                          "waiverReason": "试图用普通撤销凭据冒充豁免"
                                        }
                                        """
                                                .formatted(cancelOptConfId, westIncVersion)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_CONFIRMATION"));

        // 2. Missing waiverReason test -> 422 VALIDATION_ERROR
        mockMvc.perform(
                        post("/api/v1/tasks/{taskId}/cancellations", reqTaskId)
                                .header("Authorization", "Bearer " + westAdmin)
                                .header("Idempotency-Key", "s07-no-waive-reason-" + tag)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "mode": "CANCEL_AND_WAIVE",
                                          "confirmationId": "%s",
                                          "expectedIncidentVersion": %d,
                                          "expectedTaskVersion": 1,
                                          "waiverReason": "   "
                                        }
                                        """
                                                .formatted(cancelOptConfId, westIncVersion)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        // Verify BOTH required task and requirement rows are UNCHANGED after rejected attempts
        String reqTaskStatus =
                jdbcTemplate.queryForObject(
                        "SELECT status FROM incident_task WHERE id = ?::uuid",
                        String.class,
                        reqTaskId);
        Long reqWaivedCount =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM incident_requirement WHERE id = ?::uuid AND waived_at IS NOT NULL",
                        Long.class,
                        reqId);
        assertThat(reqTaskStatus).isEqualTo("ASSIGNED");
        assertThat(reqWaivedCount).isZero();

        // Cross-campus admin cannot cancel west task -> 404
        mockMvc.perform(
                        post("/api/v1/tasks/{taskId}/cancellations", optTaskId)
                                .header("Authorization", "Bearer " + eastAdmin)
                                .header("Idempotency-Key", "s07-cross-cancel-" + tag)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "mode": "CANCEL_TASK",
                                          "confirmationId": "%s",
                                          "expectedIncidentVersion": %d,
                                          "expectedTaskVersion": 1
                                        }
                                        """
                                                .formatted(cancelOptConfId, westIncVersion)))
                .andExpect(status().isNotFound());

        // 3. Concurrency Race A: ACCEPT review vs CANCEL_TASK on optTask after submitting final result
        MvcResult optFbRes =
                mockMvc.perform(
                                post("/api/v1/tasks/{taskId}/feedback", optTaskId)
                                        .header("Authorization", "Bearer " + respWest)
                                        .header("Idempotency-Key", "s07-opt-fb-" + tag)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "kind": "FINAL_RESULT",
                                                  "content": "可选提示牌已巡检完成",
                                                  "expectedTaskVersion": 1,
                                                  "attachmentIds": []
                                                }
                                                """))
                        .andExpect(status().isCreated())
                        .andReturn();
        String optFbId =
                objectMapper
                        .readTree(optFbRes.getResponse().getContentAsString())
                        .path("feedback")
                        .path("feedbackId")
                        .asText();

        // Confirm a fresh CANCEL_TASK against optTask version 2
        String cancelOptDraftV2 =
                createActionDraft(
                        westAdmin,
                        "CANCEL_TASK",
                        optTaskId,
                        """
                        {
                          "incidentId": "%s",
                          "expectedIncidentVersion": %d,
                          "reason": "并发撤销测试"
                        }
                        """
                                .formatted(westIncidentId, westIncVersion),
                        "s07-west-cancel-opt-v2-" + tag);
        String cancelOptConfV2 = confirmActionDraft(westAdmin, cancelOptDraftV2, 1, 2L, List.of());

        final String finalOptTaskId = optTaskId;
        long raceIncVersion = westIncVersion;
        ConcurrencyRaceRunner.RaceSummary<Integer> raceA =
                ConcurrencyRaceRunner.runHttpStatusRace(
                        2,
                        idx -> {
                            if (idx == 0) {
                                return mockMvc.perform(
                                                post("/api/v1/tasks/{taskId}/reviews", finalOptTaskId)
                                                        .header("Authorization", "Bearer " + westAdmin)
                                                        .header("Idempotency-Key", "s07-raceA-acc-" + tag)
                                                        .contentType(MediaType.APPLICATION_JSON)
                                                        .content(
                                                                """
                                                                {
                                                                  "feedbackId": "%s",
                                                                  "result": "ACCEPT",
                                                                  "reason": "并发验收",
                                                                  "expectedTaskVersion": 2
                                                                }
                                                                """
                                                                        .formatted(optFbId)))
                                        .andReturn()
                                        .getResponse()
                                        .getStatus();
                            }
                            return mockMvc.perform(
                                            post("/api/v1/tasks/{taskId}/cancellations", finalOptTaskId)
                                                    .header("Authorization", "Bearer " + westAdmin)
                                                    .header("Idempotency-Key", "s07-raceA-can-" + tag)
                                                    .contentType(MediaType.APPLICATION_JSON)
                                                    .content(
                                                            """
                                                            {
                                                              "mode": "CANCEL_TASK",
                                                              "confirmationId": "%s",
                                                              "expectedIncidentVersion": %d,
                                                              "expectedTaskVersion": 2
                                                            }
                                                            """
                                                                    .formatted(
                                                                            cancelOptConfV2,
                                                                            raceIncVersion)))
                                    .andReturn()
                                    .getResponse()
                                    .getStatus();
                        });
        List<Integer> raceAStatuses =
                raceA.outcomes().stream().map(ConcurrencyRaceRunner.AttemptOutcome::result).toList();
        assertThat(raceAStatuses).containsExactlyInAnyOrder(201, 409);

        // Refresh incident version after Race A
        westIncVersion =
                objectMapper
                        .readTree(
                                mockMvc.perform(
                                                get("/api/v1/incidents/{id}", westIncidentId)
                                                        .header("Authorization", "Bearer " + westAdmin))
                                        .andExpect(status().isOk())
                                        .andReturn()
                                        .getResponse()
                                        .getContentAsString())
                        .path("version")
                        .asLong();

        // 4. Valid CANCEL_AND_WAIVE on required task -> same confirmationId on both rows, 2 facts, 1 receipt
        String waiveDraftId =
                createActionDraft(
                        westAdmin,
                        "CANCEL_AND_WAIVE",
                        reqTaskId,
                        """
                        {
                          "incidentId": "%s",
                          "expectedIncidentVersion": %d,
                          "reason": "物业值班已现场收走倒伏展板",
                          "waiverReason": "经物业与值班员双人复核确认倒伏展板已彻底移除，该必办事项无需再行派工"
                        }
                        """
                                .formatted(westIncidentId, westIncVersion),
                        "s07-west-waive-draft-" + tag);
        String waiveConfId = confirmActionDraft(westAdmin, waiveDraftId, 1, 1L, List.of());

        MvcResult waiveRes =
                mockMvc.perform(
                                post("/api/v1/tasks/{taskId}/cancellations", reqTaskId)
                                        .header("Authorization", "Bearer " + westAdmin)
                                        .header("Idempotency-Key", "s07-west-waive-exec-" + tag)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "mode": "CANCEL_AND_WAIVE",
                                                  "confirmationId": "%s",
                                                  "expectedIncidentVersion": %d,
                                                  "expectedTaskVersion": 1,
                                                  "waiverReason": "经物业与值班员双人复核确认倒伏展板已彻底移除，该必办事项无需再行派工"
                                                }
                                                """
                                                        .formatted(waiveConfId, westIncVersion)))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.task.status").value("CANCELLED"))
                        .andExpect(jsonPath("$.requirement.waived").value(true))
                        .andExpect(jsonPath("$.requirement.waiverConfirmationId").value(waiveConfId))
                        .andReturn();
        westIncVersion =
                objectMapper
                        .readTree(waiveRes.getResponse().getContentAsString())
                        .path("incidentVersion")
                        .asLong();

        // Verify DB facts & receipt for CANCEL_AND_WAIVE
        Long waiveFactCount =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM audit_fact WHERE confirmation_id = ?::uuid",
                        Long.class,
                        waiveConfId);
        Long waiveReceiptCount =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM command_receipt WHERE confirmation_id = ?::uuid",
                        Long.class,
                        waiveConfId);
        assertThat(waiveFactCount).isEqualTo(2L);
        assertThat(waiveReceiptCount).isEqualTo(1L);

        // 5. Concurrency Race B: Closure vs New Task Dispatch on westIncidentId (both confirmed against westIncVersion)
        String raceCloseDraft =
                createActionDraft(
                        westAdmin,
                        "CLOSE_INCIDENT",
                        westIncidentId,
                        """
                        {
                          "mode": "NORMAL",
                          "conclusion": "全部任务已终态且必办事项已明确豁免，准予结案。",
                          "verifiedEvidenceRefs": [],
                          "attachmentIds": []
                        }
                        """,
                        "s07-raceB-close-draft-" + tag);
        String raceCloseConf = confirmActionDraft(westAdmin, raceCloseDraft, 1, westIncVersion, List.of());

        String raceDispDraft =
                createActionDraft(
                        westAdmin,
                        "DISPATCH_TASKS",
                        westIncidentId,
                        """
                        {
                          "note": "并发新增巡检任务",
                          "items": [
                            {
                              "itemId": "race-extra-1",
                              "mode": "NEW",
                              "title": "并发新增复查任务",
                              "requirementDescription": "可选复查",
                              "required": false,
                              "assigneeId": "%s",
                              "acceptanceCriteria": "完成复查"
                            }
                          ]
                        }
                        """
                                .formatted(RESP_WEST1_ID),
                        "s07-raceB-disp-draft-" + tag);
        String raceDispConf =
                confirmActionDraft(westAdmin, raceDispDraft, 1, westIncVersion, List.of("race-extra-1"));

        long raceBVersion = westIncVersion;
        ConcurrencyRaceRunner.RaceSummary<Integer> raceB =
                ConcurrencyRaceRunner.runHttpStatusRace(
                        2,
                        idx -> {
                            if (idx == 0) {
                                return mockMvc.perform(
                                                post("/api/v1/incidents/{id}/closures", westIncidentId)
                                                        .header("Authorization", "Bearer " + westAdmin)
                                                        .header("Idempotency-Key", "s07-raceB-close-" + tag)
                                                        .contentType(MediaType.APPLICATION_JSON)
                                                        .content(
                                                                """
                                                                {
                                                                  "confirmationId": "%s",
                                                                  "expectedIncidentVersion": %d
                                                                }
                                                                """
                                                                        .formatted(
                                                                                raceCloseConf,
                                                                                raceBVersion)))
                                        .andReturn()
                                        .getResponse()
                                        .getStatus();
                            }
                            return mockMvc.perform(
                                            post("/api/v1/incidents/{id}/dispatches", westIncidentId)
                                                    .header("Authorization", "Bearer " + westAdmin)
                                                    .header("Idempotency-Key", "s07-raceB-disp-" + tag)
                                                    .contentType(MediaType.APPLICATION_JSON)
                                                    .content(
                                                            """
                                                            {
                                                              "confirmationId": "%s",
                                                              "expectedIncidentVersion": %d
                                                            }
                                                            """
                                                                    .formatted(
                                                                            raceDispConf,
                                                                            raceBVersion)))
                                    .andReturn()
                                    .getResponse()
                                    .getStatus();
                        });
        List<Integer> raceBStatuses =
                raceB.outcomes().stream().map(ConcurrencyRaceRunner.AttemptOutcome::result).toList();
        assertThat(raceBStatuses).containsExactlyInAnyOrder(201, 409);

        // Invariant: if CLOSED, ZERO open tasks exist on this incident
        String finalPhase =
                jdbcTemplate.queryForObject(
                        "SELECT phase FROM incident WHERE id = ?::uuid",
                        String.class,
                        westIncidentId);
        if ("CLOSED".equals(finalPhase)) {
            Long openTasksOnClosed =
                    jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM incident_task WHERE incident_id = ?::uuid AND status NOT IN ('ACCEPTED', 'CANCELLED')",
                            Long.class,
                            westIncidentId);
            assertThat(openTasksOnClosed).isZero();
        }
    }

    // ===== Helpers =====

    private String signIn(String login) throws Exception {
        MvcResult res =
                mockMvc.perform(
                                post("/api/v1/auth/sessions")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {"login": "%s", "password": "campuswatch-demo"}
                                                """
                                                        .formatted(login)))
                        .andExpect(status().isCreated())
                        .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("accessToken").asText();
    }

    private String uploadFile(String token, String purpose, String filename) throws Exception {
        MvcResult res =
                mockMvc.perform(
                                multipart("/api/v1/files")
                                        .file(
                                                new MockMultipartFile(
                                                        "file", filename, "image/png", PNG_BYTES))
                                        .param("purpose", purpose)
                                        .header("Authorization", "Bearer " + token))
                        .andExpect(status().isCreated())
                        .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("fileId").asText();
    }

    private String publishEastStormWarning(String adminToken, String tag) throws Exception {
        MvcResult draftRes =
                mockMvc.perform(
                                post("/api/v1/action-drafts")
                                        .header("Authorization", "Bearer " + adminToken)
                                        .header("Idempotency-Key", "s07-warn-draft-" + tag)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "actionType": "PUBLISH_NOTICE",
                                                  "payload": {
                                                    "noticeKind": "WARNING",
                                                    "deliveryKind": "INITIAL",
                                                    "title": "东校区暴雨黄色预警（S07闭环验证）",
                                                    "body": "东门地下通道易积水，请师生绕行北门并注意安全。",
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
        String audienceDigest = draftJson.path("audiencePreview").path("audienceDigest").asText();

        MvcResult confRes =
                mockMvc.perform(
                                post("/api/v1/action-drafts/{id}/confirmations", draftId)
                                        .header("Authorization", "Bearer " + adminToken)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "revisionNo": 1,
                                                  "expectedTargetVersion": 0,
                                                  "reviewedAudienceDigest": "%s"
                                                }
                                                """
                                                        .formatted(audienceDigest)))
                        .andExpect(status().isCreated())
                        .andReturn();
        String confId =
                objectMapper.readTree(confRes.getResponse().getContentAsString()).path("confirmationId").asText();

        MvcResult pubRes =
                mockMvc.perform(
                                post("/api/v1/notices/{noticeId}/deliveries", noticeId)
                                        .header("Authorization", "Bearer " + adminToken)
                                        .header("Idempotency-Key", "s07-warn-pub-" + tag)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {"confirmationId": "%s", "deliveryKind": "INITIAL", "expectedNoticeVersion": 0}
                                                """
                                                        .formatted(confId)))
                        .andExpect(status().isCreated())
                        .andReturn();
        return objectMapper
                .readTree(pubRes.getResponse().getContentAsString())
                .path("delivery")
                .path("deliveryId")
                .asText();
    }

    private String createReport(
            String token,
            String campusId,
            String location,
            String desc,
            String sourceDeliveryId,
            String key)
            throws Exception {
        String sourceField =
                sourceDeliveryId == null ? "null" : "\"" + sourceDeliveryId + "\"";
        MvcResult res =
                mockMvc.perform(
                                post("/api/v1/reports")
                                        .header("Authorization", "Bearer " + token)
                                        .header("Idempotency-Key", key)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "occurredCampusId": "%s",
                                                  "location": "%s",
                                                  "description": "%s",
                                                  "sourceDeliveryId": %s,
                                                  "attachmentIds": []
                                                }
                                                """
                                                        .formatted(campusId, location, desc, sourceField)))
                        .andExpect(status().isCreated())
                        .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("reportId").asText();
    }

    private String acceptNewIncident(
            String adminToken, String reportId, boolean adoptWarning, String key) throws Exception {
        MvcResult res =
                mockMvc.perform(
                                post("/api/v1/reports/{id}/reviews", reportId)
                                        .header("Authorization", "Bearer " + adminToken)
                                        .header("Idempotency-Key", key)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "decision": "ACCEPT_NEW_INCIDENT",
                                                  "expectedVersion": 1,
                                                  "adoptSourceWarning": %s,
                                                  "reason": "受理新建事件"
                                                }
                                                """
                                                        .formatted(adoptWarning)))
                        .andExpect(status().isOk())
                        .andReturn();
        return objectMapper
                .readTree(res.getResponse().getContentAsString())
                .path("incident")
                .path("incidentId")
                .asText();
    }

    private void mergeReportIntoIncident(
            String adminToken, String reportId, String incidentId, String key) throws Exception {
        mockMvc.perform(
                        post("/api/v1/reports/{id}/reviews", reportId)
                                .header("Authorization", "Bearer " + adminToken)
                                .header("Idempotency-Key", key)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "decision": "MERGE_INTO_INCIDENT",
                                          "expectedVersion": 1,
                                          "targetIncidentId": "%s",
                                          "reason": "同一处积水归并"
                                        }
                                        """
                                                .formatted(incidentId)))
                .andExpect(status().isOk());
    }

    private long gradeIncident(
            String adminToken, String incidentId, String riskLevel, String key) throws Exception {
        long currentVersion =
                objectMapper
                        .readTree(
                                mockMvc.perform(
                                                get("/api/v1/incidents/{id}", incidentId)
                                                        .header("Authorization", "Bearer " + adminToken))
                                        .andExpect(status().isOk())
                                        .andReturn()
                                        .getResponse()
                                        .getContentAsString())
                        .path("version")
                        .asLong();

        String draftId =
                createActionDraft(
                        adminToken,
                        "SET_RISK_LEVEL",
                        incidentId,
                        """
                        {
                          "newRisk": "%s",
                          "facts": "现场核实确认风险",
                          "basisRefs": [],
                          "reason": "按校园应急预案定级"
                        }
                        """
                                .formatted(riskLevel),
                        key + "-draft");
        String confId = confirmActionDraft(adminToken, draftId, 1, currentVersion, List.of());

        MvcResult execRes =
                mockMvc.perform(
                                post("/api/v1/incidents/{id}/risk-decisions", incidentId)
                                        .header("Authorization", "Bearer " + adminToken)
                                        .header("Idempotency-Key", key)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "confirmationId": "%s",
                                                  "expectedIncidentVersion": %d
                                                }
                                                """
                                                        .formatted(confId, currentVersion)))
                        .andExpect(status().isCreated())
                        .andReturn();
        return objectMapper
                .readTree(execRes.getResponse().getContentAsString())
                .path("incident")
                .path("version")
                .asLong();
    }

    private String createActionDraft(
            String adminToken, String actionType, String targetRef, String payloadJson, String key)
            throws Exception {
        MvcResult res =
                mockMvc.perform(
                                post("/api/v1/action-drafts")
                                        .header("Authorization", "Bearer " + adminToken)
                                        .header("Idempotency-Key", key)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "actionType": "%s",
                                                  "targetRef": "%s",
                                                  "payload": %s
                                                }
                                                """
                                                        .formatted(actionType, targetRef, payloadJson)))
                        .andExpect(status().isCreated())
                        .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("draftId").asText();
    }

    private String confirmActionDraft(
            String adminToken,
            String draftId,
            int revisionNo,
            long expectedTargetVersion,
            List<String> selectedItemIds)
            throws Exception {
        String selectedJson = objectMapper.writeValueAsString(selectedItemIds);
        MvcResult res =
                mockMvc.perform(
                                post("/api/v1/action-drafts/{id}/confirmations", draftId)
                                        .header("Authorization", "Bearer " + adminToken)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "revisionNo": %d,
                                                  "expectedTargetVersion": %d,
                                                  "selectedItemIds": %s
                                                }
                                                """
                                                        .formatted(
                                                                revisionNo,
                                                                expectedTargetVersion,
                                                                selectedJson)))
                        .andExpect(status().isCreated())
                        .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("confirmationId").asText();
    }

    private JsonNode dispatchTasksBatch(
            String adminToken,
            String incidentId,
            long expectedIncidentVersion,
            String payloadJson,
            List<String> selectedItemIds,
            String key)
            throws Exception {
        String draftId =
                createActionDraft(adminToken, "DISPATCH_TASKS", incidentId, payloadJson, key + "-draft");
        String confId =
                confirmActionDraft(adminToken, draftId, 1, expectedIncidentVersion, selectedItemIds);
        MvcResult res =
                mockMvc.perform(
                                post("/api/v1/incidents/{id}/dispatches", incidentId)
                                        .header("Authorization", "Bearer " + adminToken)
                                        .header("Idempotency-Key", key)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "confirmationId": "%s",
                                                  "expectedIncidentVersion": %d
                                                }
                                                """
                                                        .formatted(confId, expectedIncidentVersion)))
                        .andExpect(status().isCreated())
                        .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }
}
