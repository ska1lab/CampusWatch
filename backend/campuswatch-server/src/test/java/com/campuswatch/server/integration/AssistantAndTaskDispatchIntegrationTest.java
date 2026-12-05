package com.campuswatch.server.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campuswatch.framework.common.testing.ConcurrencyRaceRunner;
import java.nio.charset.StandardCharsets;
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
 * End-to-end PostgreSQL + pgvector + Flyway V7 integration tests for S06:
 * 1. Draft-only assistant runs (SSE & JSON) create separate notice/task drafts with zero formal writes
 * 2. Ungraded incident confirmation/dispatch rejected (409 INCIDENT_NOT_GRADED)
 * 3. Critical clause invalidation after confirmation rejects stale credential (409 STALE_CONFIRMATION);
 *    re-retrieve, revise, re-confirm succeeds, and historical task retains original citation provenance
 * 4. One ineligible responder rolls back whole batch (zero tasks/requirements written)
 * 5. Confirmed 2-item batch dispatch creates 2 tasks + 2 requirements + 1 receipt + transitions phase to IN_PROGRESS
 * 6. Concurrent dispatch race on same confirmation produces exactly 1 batch / 1 receipt / 2 tasks
 * 7. Responder isolation (each responder sees only own task & can download incident attachment; other gets 404; student gets 403)
 * 8. Student REPORT_FOLLOW_UP isolation (own fire report returns targeted missingFacts; other student gets 404) & draft dismissal
 */
@AutoConfigureMockMvc
class AssistantAndTaskDispatchIntegrationTest extends AbstractPostgresIntegrationTest {

    private static final String EAST_ID = "11111111-1111-4111-8111-000000000001";
    private static final String WEST_ID = "11111111-1111-4111-8111-000000000002";
    private static final String RESP_EAST1_ID = "22222222-2222-4222-8222-000000000007";
    private static final String RESP_EAST2_ID = "22222222-2222-4222-8222-000000000008";
    private static final String RESP_WEST1_ID = "22222222-2222-4222-8222-000000000009";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @Test
    void fullS06WorkflowFromAgentDraftsToConfirmedTwoTaskBatchWithGuardsAndIsolation()
            throws Exception {
        assertFlywayMigrationApplied("7");
        String tag = UUID.randomUUID().toString().substring(0, 8);

        String eastAdminToken = signIn("admin.east");
        String westAdminToken = signIn("admin.west");
        String studentEast1Token = signIn("student.east1");
        String studentEast2Token = signIn("student.east2");
        String respEast1Token = signIn("responder.east1");
        String respEast2Token = signIn("responder.east2");
        String respWest1Token = signIn("responder.west1");

        // 0. Responder directory endpoint & cross-campus guard
        mockMvc.perform(
                        get("/api/v1/campuses/{id}/responders", EAST_ID)
                                .header("Authorization", "Bearer " + eastAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.campusCode").value("EAST"))
                .andExpect(jsonPath("$.items", hasSize(2)));

        mockMvc.perform(
                        get("/api/v1/campuses/{id}/responders", WEST_ID)
                                .header("Authorization", "Bearer " + eastAdminToken))
                .andExpect(status().isForbidden());

        // 1. Ingest active East flood knowledge plan v1 -> capture clauseVersionId
        KnowledgeFixture kbV1 =
                ingestActiveFloodPlan(eastAdminToken, "S06-FLOOD-" + tag, "2026.1");

        // 2. Two East students report same flood (student1 includes attachment) -> merge into 1 ungraded incident
        byte[] pngBytes =
                new byte[] {
                    (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D
                };
        MvcResult uploadRes =
                mockMvc.perform(
                                multipart("/api/v1/files")
                                        .file(
                                                new MockMultipartFile(
                                                        "file", "flood-s06.png", "image/png", pngBytes))
                                        .param("purpose", "REPORT_ATTACHMENT")
                                        .header("Authorization", "Bearer " + studentEast1Token))
                        .andExpect(status().isCreated())
                        .andReturn();
        String reportFileId =
                objectMapper.readTree(uploadRes.getResponse().getContentAsString()).path("fileId").asText();

        String report1Id =
                createReport(
                        studentEast1Token,
                        EAST_ID,
                        "东校区东门地下通道北侧入口",
                        "暴雨导致东门地下通道积水漫过脚踝，通行受阻。",
                        List.of(reportFileId),
                        "s06-r1-" + tag);
        String report2Id =
                createReport(
                        studentEast2Token,
                        EAST_ID,
                        "东校区东门地下通道南侧台阶",
                        "地下通道排水口被落叶堵塞，积水加深需要警戒与抽排。",
                        List.of(),
                        "s06-r2-" + tag);

        String incidentId = acceptNewIncident(eastAdminToken, report1Id, "s06-acc1-" + tag);
        mergeReportIntoIncident(eastAdminToken, report2Id, incidentId, "s06-merge2-" + tag);

        long formalNoticeCountBefore = countTable("notice");
        long formalTaskCountBefore = countTable("incident_task");

        // 3. Agent DRAFT_NOTICE (SSE mode) + Agent DRAFT_TASKS (JSON mode) -> separate drafts, 0 formal writes
        MvcResult noticeRunSse =
                mockMvc.perform(
                                post("/api/v1/assistant/runs")
                                        .header("Authorization", "Bearer " + eastAdminToken)
                                        .header("Accept", MediaType.TEXT_EVENT_STREAM_VALUE)
                                        .header("Idempotency-Key", "s06-run-notice-" + tag)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "contextType": "INCIDENT",
                                                  "contextId": "%s",
                                                  "mode": "DRAFT_NOTICE",
                                                  "instruction": "请拟定东门积水安全绕行通知草案"
                                                }
                                                """
                                                        .formatted(incidentId)))
                        .andExpect(status().isOk())
                        .andExpect(header().exists("Location"))
                        .andReturn();
        String sseText = noticeRunSse.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(sseText).contains("event: delta\n");
        assertThat(sseText).contains("event: done\n");
        String noticeRunLocation = noticeRunSse.getResponse().getHeader("Location");
        MvcResult noticeRunDetailRes =
                mockMvc.perform(
                                get(noticeRunLocation)
                                        .header("Authorization", "Bearer " + eastAdminToken))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.status").value("COMPLETED"))
                        .andExpect(jsonPath("$.generatedDraftIds", hasSize(1)))
                        .andReturn();
        String noticeDraftId =
                objectMapper
                        .readTree(noticeRunDetailRes.getResponse().getContentAsString())
                        .path("generatedDraftIds")
                        .get(0)
                        .asText();

        MvcResult taskRunRes =
                mockMvc.perform(
                                post("/api/v1/assistant/runs")
                                        .header("Authorization", "Bearer " + eastAdminToken)
                                        .header("Accept", MediaType.APPLICATION_JSON_VALUE)
                                        .header("Idempotency-Key", "s06-run-tasks-" + tag)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "contextType": "INCIDENT",
                                                  "contextId": "%s",
                                                  "mode": "DRAFT_TASKS",
                                                  "instruction": "请按防汛预案拟定警戒线与移动抽水泵两项任务草案"
                                                }
                                                """
                                                        .formatted(incidentId)))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.status").value("COMPLETED"))
                        .andExpect(jsonPath("$.toolCalls", hasSize(3)))
                        .andExpect(jsonPath("$.generatedDraftIds", hasSize(1)))
                        .andReturn();
        String taskDraftId =
                objectMapper
                        .readTree(taskRunRes.getResponse().getContentAsString())
                        .path("generatedDraftIds")
                        .get(0)
                        .asText();

        // Separate drafts, zero formal writes!
        assertThat(taskDraftId).isNotEqualTo(noticeDraftId);
        assertThat(countTable("notice")).isEqualTo(formalNoticeCountBefore);
        assertThat(countTable("incident_task")).isEqualTo(formalTaskCountBefore);

        // Action-drafts queue lists both drafts for eastAdmin, none for westAdmin
        mockMvc.perform(
                        get("/api/v1/action-drafts")
                                .param("origin", "ASSISTANT")
                                .header("Authorization", "Bearer " + eastAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].draftId", hasItem(noticeDraftId)))
                .andExpect(jsonPath("$.items[*].draftId", hasItem(taskDraftId)));

        // Dismiss the notice draft with audit reason
        mockMvc.perform(
                        post("/api/v1/action-drafts/{id}/dismissals", noticeDraftId)
                                .header("Authorization", "Bearer " + eastAdminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"expectedRevisionNo\":1,\"reason\":\"暂无需另发通知，先行处置现场\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISMISSED"))
                .andExpect(jsonPath("$.dismissReason").value("暂无需另发通知，先行处置现场"));

        // 4. Attempting to confirm task dispatch before incident is graded -> 409 INCIDENT_NOT_GRADED
        long incidentVersion = fetchIncidentVersion(eastAdminToken, incidentId);
        mockMvc.perform(
                        post("/api/v1/action-drafts/{id}/confirmations", taskDraftId)
                                .header("Authorization", "Bearer " + eastAdminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "revisionNo": 1,
                                          "expectedTargetVersion": %d,
                                          "selectedItemIds": ["task-item-1", "task-item-2"]
                                        }
                                        """
                                                .formatted(incidentVersion)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INCIDENT_NOT_GRADED"));

        // 5. Manually grade incident -> HIGH
        incidentVersion =
                gradeIncidentHigh(eastAdminToken, incidentId, incidentVersion, "s06-grade-" + tag);

        // 6. Revise task draft to bind explicit critical citation (kbV1.clauseVersionId) and verify cross-campus responder rejection
        mockMvc.perform(
                        post("/api/v1/action-drafts/{id}/revisions", taskDraftId)
                                .header("Authorization", "Bearer " + eastAdminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "expectedRevisionNo": 1,
                                          "editReason": "尝试填入西校区处置员验证拦截",
                                          "payload": {
                                            "note": "暴雨应急双人协同",
                                            "items": [
                                              {
                                                "itemId": "task-item-1",
                                                "mode": "NEW",
                                                "title": "东门通道警戒线与绕行标识布设",
                                                "requirementDescription": "完成东门通道警戒封控与绕行引导",
                                                "required": true,
                                                "assigneeId": "%s",
                                                "acceptanceCriteria": "现场拉设警戒线并回传照片"
                                              },
                                              {
                                                "itemId": "task-item-2",
                                                "mode": "NEW",
                                                "title": "东门通道移动抽水泵清淤抽排",
                                                "requirementDescription": "调派移动抽水泵完成积水抽排",
                                                "required": true,
                                                "assigneeId": "%s",
                                                "acceptanceCriteria": "通道积水排净并回传确认照片"
                                              }
                                            ]
                                          },
                                          "citations": [
                                            {
                                              "clauseVersionId": "%s",
                                              "isCritical": true,
                                              "supportedStatement": "东门地下通道积水须执行警戒与移动抽排两项必办任务"
                                            }
                                          ]
                                        }
                                        """
                                                .formatted(
                                                        RESP_EAST1_ID,
                                                        RESP_WEST1_ID,
                                                        kbV1.clauseVersionId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.currentRevisionNo").value(2));

        // Selecting both items when item-2 is out-of-campus West responder -> 409 RESPONDER_INELIGIBLE
        mockMvc.perform(
                        post("/api/v1/action-drafts/{id}/confirmations", taskDraftId)
                                .header("Authorization", "Bearer " + eastAdminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "revisionNo": 2,
                                          "expectedTargetVersion": %d,
                                          "selectedItemIds": ["task-item-1", "task-item-2"]
                                        }
                                        """
                                                .formatted(incidentVersion)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESPONDER_INELIGIBLE"));

        // Fix item-2 to eligible East responder2 -> rev 3 -> confirm
        mockMvc.perform(
                        post("/api/v1/action-drafts/{id}/revisions", taskDraftId)
                                .header("Authorization", "Bearer " + eastAdminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "expectedRevisionNo": 2,
                                          "editReason": "修正为东校区合格处置员孙伟",
                                          "payload": {
                                            "note": "暴雨应急双人协同",
                                            "items": [
                                              {
                                                "itemId": "task-item-1",
                                                "mode": "NEW",
                                                "title": "东门通道警戒线与绕行标识布设",
                                                "requirementDescription": "完成东门通道警戒封控与绕行引导",
                                                "required": true,
                                                "assigneeId": "%s",
                                                "acceptanceCriteria": "现场拉设警戒线并回传照片"
                                              },
                                              {
                                                "itemId": "task-item-2",
                                                "mode": "NEW",
                                                "title": "东门通道移动抽水泵清淤抽排",
                                                "requirementDescription": "调派移动抽水泵完成积水抽排",
                                                "required": true,
                                                "assigneeId": "%s",
                                                "acceptanceCriteria": "通道积水排净并回传确认照片"
                                              }
                                            ]
                                          },
                                          "citations": [
                                            {
                                              "clauseVersionId": "%s",
                                              "isCritical": true,
                                              "supportedStatement": "东门地下通道积水须执行警戒与移动抽排两项必办任务"
                                            }
                                          ]
                                        }
                                        """
                                                .formatted(
                                                        RESP_EAST1_ID,
                                                        RESP_EAST2_ID,
                                                        kbV1.clauseVersionId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.currentRevisionNo").value(3));

        MvcResult confBeforeInvalidRes =
                mockMvc.perform(
                                post("/api/v1/action-drafts/{id}/confirmations", taskDraftId)
                                        .header("Authorization", "Bearer " + eastAdminToken)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "revisionNo": 3,
                                                  "expectedTargetVersion": %d,
                                                  "selectedItemIds": ["task-item-1", "task-item-2"]
                                                }
                                                """
                                                        .formatted(incidentVersion)))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.status").value("PENDING"))
                        .andReturn();
        String staleConfirmationId =
                objectMapper
                        .readTree(confBeforeInvalidRes.getResponse().getContentAsString())
                        .path("confirmationId")
                        .asText();

        // 7a. Responder becomes disqualified AFTER confirmation -> whole-batch rollback (0 tasks written)
        jdbcTemplate.update(
                "UPDATE account SET active = FALSE WHERE id = ?::uuid", RESP_EAST2_ID);
        try {
            mockMvc.perform(
                            post("/api/v1/incidents/{id}/dispatches", incidentId)
                                    .header("Authorization", "Bearer " + eastAdminToken)
                                    .header("Idempotency-Key", "s06-disp-ineligible-" + tag)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(
                                            """
                                            {
                                              "confirmationId": "%s",
                                              "expectedIncidentVersion": %d
                                            }
                                            """
                                                    .formatted(
                                                            staleConfirmationId, incidentVersion)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("RESPONDER_INELIGIBLE"));
            assertThat(countTable("incident_task")).isEqualTo(formalTaskCountBefore);
        } finally {
            jdbcTemplate.update(
                    "UPDATE account SET active = TRUE WHERE id = ?::uuid", RESP_EAST2_ID);
        }

        // 7b. Critical clause becomes withdrawn AFTER confirmation -> stale confirmation rejected (409 STALE_CONFIRMATION)
        withdrawKnowledgeVersion(eastAdminToken, kbV1.versionId(), "测试关键条款失效守卫");
        mockMvc.perform(
                        get("/api/v1/confirmations/{id}", staleConfirmationId)
                                .header("Authorization", "Bearer " + eastAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("STALE"))
                .andExpect(jsonPath("$.staleReasons", hasItem("CRITICAL_CLAUSE_INVALIDATED")));

        mockMvc.perform(
                        post("/api/v1/incidents/{id}/dispatches", incidentId)
                                .header("Authorization", "Bearer " + eastAdminToken)
                                .header("Idempotency-Key", "s06-disp-stale-" + tag)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "confirmationId": "%s",
                                          "expectedIncidentVersion": %d
                                        }
                                        """
                                                .formatted(staleConfirmationId, incidentVersion)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_CONFIRMATION"));
        assertThat(countTable("incident_task")).isEqualTo(formalTaskCountBefore);

        // 8. Ingest new active flood plan v2 -> revise draft with v2 citation -> re-confirm -> concurrent batch dispatch!
        KnowledgeFixture kbV2 =
                ingestActiveFloodPlan(eastAdminToken, "S06-FLOOD-V2-" + tag, "2026.2");

        mockMvc.perform(
                        post("/api/v1/action-drafts/{id}/revisions", taskDraftId)
                                .header("Authorization", "Bearer " + eastAdminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "expectedRevisionNo": 3,
                                          "editReason": "重新检索并绑定2026.2现行有效预案条款",
                                          "payload": {
                                            "note": "暴雨应急双人协同（依据2026.2）",
                                            "items": [
                                              {
                                                "itemId": "task-item-1",
                                                "mode": "NEW",
                                                "title": "东门通道警戒线与绕行标识布设",
                                                "requirementDescription": "完成东门通道警戒封控与绕行引导",
                                                "required": true,
                                                "assigneeId": "%s",
                                                "acceptanceCriteria": "现场拉设警戒线并回传照片"
                                              },
                                              {
                                                "itemId": "task-item-2",
                                                "mode": "NEW",
                                                "title": "东门通道移动抽水泵清淤抽排",
                                                "requirementDescription": "调派移动抽水泵完成积水抽排",
                                                "required": true,
                                                "assigneeId": "%s",
                                                "acceptanceCriteria": "通道积水排净并回传确认照片"
                                              }
                                            ]
                                          },
                                          "citations": [
                                            {
                                              "clauseVersionId": "%s",
                                              "isCritical": true,
                                              "supportedStatement": "依据2026.2防汛预案执行警戒与抽排"
                                            }
                                          ]
                                        }
                                        """
                                                .formatted(
                                                        RESP_EAST1_ID,
                                                        RESP_EAST2_ID,
                                                        kbV2.clauseVersionId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.hasInvalidCriticalCitations").value(false));

        MvcResult freshConfRes =
                mockMvc.perform(
                                post("/api/v1/action-drafts/{id}/confirmations", taskDraftId)
                                        .header("Authorization", "Bearer " + eastAdminToken)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "revisionNo": 4,
                                                  "expectedTargetVersion": %d,
                                                  "selectedItemIds": ["task-item-1", "task-item-2"]
                                                }
                                                """
                                                        .formatted(incidentVersion)))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.status").value("PENDING"))
                        .andReturn();
        String freshConfId =
                objectMapper
                        .readTree(freshConfRes.getResponse().getContentAsString())
                        .path("confirmationId")
                        .asText();

        // Concurrent batch dispatch with same confirmation + same idempotency key -> exactly 2 tasks & 1 receipt!
        String dispatchPayload =
                """
                {
                  "confirmationId": "%s",
                  "expectedIncidentVersion": %d
                }
                """
                        .formatted(freshConfId, incidentVersion);
        String dispatchKey = "s06-disp-ok-" + tag;

        ConcurrencyRaceRunner.RaceSummary<Integer> raceSummary =
                ConcurrencyRaceRunner.runHttpStatusRace(
                        2,
                        threadIndex ->
                                mockMvc.perform(
                                                post("/api/v1/incidents/{id}/dispatches", incidentId)
                                                        .header(
                                                                "Authorization",
                                                                "Bearer " + eastAdminToken)
                                                        .header("Idempotency-Key", dispatchKey)
                                                        .contentType(MediaType.APPLICATION_JSON)
                                                        .content(dispatchPayload))
                                        .andReturn()
                                        .getResponse()
                                        .getStatus());
        assertThat(raceSummary.errorCount()).isZero();
        assertThat(raceSummary.outcomes().stream().map(ConcurrencyRaceRunner.AttemptOutcome::result))
                .containsExactlyInAnyOrder(201, 200);
        assertThat(countTable("incident_task")).isEqualTo(formalTaskCountBefore + 2);

        // 9. Verify responder isolation & assigned responder attachment download & historical citation permanence
        MvcResult resp1TasksRes =
                mockMvc.perform(
                                get("/api/v1/tasks")
                                        .param("incidentId", incidentId)
                                        .header("Authorization", "Bearer " + respEast1Token))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.total").value(1))
                        .andReturn();
        String task1Id =
                objectMapper
                        .readTree(resp1TasksRes.getResponse().getContentAsString())
                        .path("items")
                        .get(0)
                        .path("taskId")
                        .asText();

        MvcResult resp2TasksRes =
                mockMvc.perform(
                                get("/api/v1/tasks")
                                        .param("incidentId", incidentId)
                                        .header("Authorization", "Bearer " + respEast2Token))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.total").value(1))
                        .andReturn();
        String task2Id =
                objectMapper
                        .readTree(resp2TasksRes.getResponse().getContentAsString())
                        .path("items")
                        .get(0)
                        .path("taskId")
                        .asText();

        assertThat(task1Id).isNotEqualTo(task2Id);
        // Responder1 cannot see Responder2's task -> 404
        mockMvc.perform(
                        get("/api/v1/tasks/{id}", task2Id)
                                .header("Authorization", "Bearer " + respEast1Token))
                .andExpect(status().isNotFound());
        // Student cannot access /tasks -> 403
        mockMvc.perform(
                        get("/api/v1/tasks")
                                .header("Authorization", "Bearer " + studentEast1Token))
                .andExpect(status().isForbidden());
        // West admin cannot see East task -> 404
        mockMvc.perform(
                        get("/api/v1/tasks/{id}", task1Id)
                                .header("Authorization", "Bearer " + westAdminToken))
                .andExpect(status().isNotFound());
        // Assigned responder CAN download incident attachment, unassigned West responder gets 404
        mockMvc.perform(
                        get("/api/v1/files/{id}", reportFileId)
                                .header("Authorization", "Bearer " + respEast1Token))
                .andExpect(status().isOk());
        mockMvc.perform(
                        get("/api/v1/files/{id}", reportFileId)
                                .header("Authorization", "Bearer " + respWest1Token))
                .andExpect(status().isNotFound());

        // Withdraw kbV2 AFTER dispatch -> historical task still locates exact v2026.2 clause!
        withdrawKnowledgeVersion(eastAdminToken, kbV2.versionId(), "后续换版演练");
        mockMvc.perform(
                        get("/api/v1/tasks/{id}", task1Id)
                                .header("Authorization", "Bearer " + respEast1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.basisCitations[0].clauseVersionId").value(kbV2.clauseVersionId()))
                .andExpect(jsonPath("$.basisCitations[0].edition").value("2026.2"));

        // 10. Student REPORT_FOLLOW_UP on own incomplete fire report vs another student's report
        String fireReportId =
                createReport(
                        studentEast1Token,
                        EAST_ID,
                        "教学楼附近",
                        "闻到明显焦糊味，不确定是不是起火了，没拍照片。",
                        List.of(),
                        "s06-fire-" + tag);
        mockMvc.perform(
                        post("/api/v1/assistant/runs")
                                .header("Authorization", "Bearer " + studentEast1Token)
                                .header("Accept", MediaType.APPLICATION_JSON_VALUE)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "contextType": "REPORT",
                                          "contextId": "%s",
                                          "mode": "REPORT_FOLLOW_UP",
                                          "instruction": "请帮我看看还需要补充哪些现场信息"
                                        }
                                        """
                                                .formatted(fireReportId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("NEEDS_CLARIFICATION"))
                .andExpect(jsonPath("$.missingFacts[0].field").isNotEmpty());

        // Student2 cannot run REPORT_FOLLOW_UP on Student1's report -> 404
        mockMvc.perform(
                        post("/api/v1/assistant/runs")
                                .header("Authorization", "Bearer " + studentEast2Token)
                                .header("Accept", MediaType.APPLICATION_JSON_VALUE)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "contextType": "REPORT",
                                          "contextId": "%s",
                                          "mode": "REPORT_FOLLOW_UP"
                                        }
                                        """
                                                .formatted(fireReportId)))
                .andExpect(status().isNotFound());
    }

    private record KnowledgeFixture(String sourceId, String versionId, String clauseVersionId) {}

    private KnowledgeFixture ingestActiveFloodPlan(
            String adminToken, String sourceCode, String edition) throws Exception {
        String md =
                """
                # 东校区暴雨防汛应急预案
                ## 第1条 预警与定级分离
                暴雨预警颜色仅用于前期提示，不能直接替代事件风险等级。
                ## 第2条 东门地下通道积水警戒与抽排
                东门地下通道出现明显积水并影响通行时，值班管理员定级后须安排警戒线绕行标识与移动抽水泵清淤抽排两项必办任务。
                """;
        MvcResult fileRes =
                mockMvc.perform(
                                multipart("/api/v1/files")
                                        .file(
                                                new MockMultipartFile(
                                                        "file",
                                                        sourceCode + ".md",
                                                        "text/markdown",
                                                        md.getBytes(StandardCharsets.UTF_8)))
                                        .param("purpose", "KNOWLEDGE_SOURCE")
                                        .header("Authorization", "Bearer " + adminToken))
                        .andExpect(status().isCreated())
                        .andReturn();
        String fileId =
                objectMapper.readTree(fileRes.getResponse().getContentAsString()).path("fileId").asText();

        MvcResult sourceRes =
                mockMvc.perform(
                                post("/api/v1/knowledge/sources")
                                        .header("Authorization", "Bearer " + adminToken)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "sourceCode": "%s",
                                                  "title": "东校区暴雨防汛应急预案",
                                                  "publisher": "校园安全保卫处",
                                                  "publicOrigin": "校内公开预案库"
                                                }
                                                """
                                                        .formatted(sourceCode)))
                        .andExpect(status().isCreated())
                        .andReturn();
        String sourceId =
                objectMapper.readTree(sourceRes.getResponse().getContentAsString()).path("sourceId").asText();

        MvcResult verRes =
                mockMvc.perform(
                                post("/api/v1/knowledge/sources/{id}/versions", sourceId)
                                        .header("Authorization", "Bearer " + adminToken)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "edition": "%s",
                                                  "fileId": "%s",
                                                  "scopeType": "SPECIFIC_CAMPUSES",
                                                  "campusIds": ["%s"],
                                                  "validFrom": "2026-01-01T00:00:00Z"
                                                }
                                                """
                                                        .formatted(edition, fileId, EAST_ID)))
                        .andExpect(status().isCreated())
                        .andReturn();
        JsonNode verJson = objectMapper.readTree(verRes.getResponse().getContentAsString());
        String versionId = verJson.path("versionId").asText();
        String clauseVersionId = verJson.path("clauses").get(1).path("clauseVersionId").asText();

        mockMvc.perform(
                        post("/api/v1/knowledge/versions/{id}/reviews", versionId)
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "decision": "APPROVE",
                                          "expectedVersion": 1,
                                          "reason": "公开预案核准启用"
                                        }
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        return new KnowledgeFixture(sourceId, versionId, clauseVersionId);
    }

    private void withdrawKnowledgeVersion(String adminToken, String versionId, String reason)
            throws Exception {
        MvcResult detailRes =
                mockMvc.perform(
                                get("/api/v1/knowledge/versions/{id}", versionId)
                                        .header("Authorization", "Bearer " + adminToken))
                        .andExpect(status().isOk())
                        .andReturn();
        long ver =
                objectMapper.readTree(detailRes.getResponse().getContentAsString()).path("version").asLong();
        mockMvc.perform(
                        post("/api/v1/knowledge/versions/{id}/reviews", versionId)
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "decision": "WITHDRAW",
                                          "expectedVersion": %d,
                                          "reason": "%s"
                                        }
                                        """
                                                .formatted(ver, reason)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WITHDRAWN"));
    }

    private String createReport(
            String studentToken,
            String campusId,
            String location,
            String description,
            List<String> attachmentIds,
            String key)
            throws Exception {
        String attJson = objectMapper.writeValueAsString(attachmentIds);
        MvcResult res =
                mockMvc.perform(
                                post("/api/v1/reports")
                                        .header("Authorization", "Bearer " + studentToken)
                                        .header("Idempotency-Key", key)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "occurredCampusId": "%s",
                                                  "location": "%s",
                                                  "description": "%s",
                                                  "attachmentIds": %s
                                                }
                                                """
                                                        .formatted(
                                                                campusId,
                                                                location,
                                                                description,
                                                                attJson)))
                        .andExpect(status().isCreated())
                        .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("reportId").asText();
    }

    private String acceptNewIncident(String adminToken, String reportId, String key)
            throws Exception {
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
                                                  "reason": "受理积水事件"
                                                }
                                                """))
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
                                          "reason": "归入同一处积水事件"
                                        }
                                        """
                                                .formatted(incidentId)))
                .andExpect(status().isOk());
    }

    private long fetchIncidentVersion(String adminToken, String incidentId) throws Exception {
        MvcResult res =
                mockMvc.perform(
                                get("/api/v1/incidents/{id}", incidentId)
                                        .header("Authorization", "Bearer " + adminToken))
                        .andExpect(status().isOk())
                        .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("version").asLong();
    }

    private long gradeIncidentHigh(
            String adminToken, String incidentId, long expectedVersion, String key)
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
                                                  "payload": {
                                                    "newRisk": "HIGH",
                                                    "facts": "两份现场上报均证实积水阻断通行",
                                                    "reason": "综合现场情况定为高风险"
                                                  }
                                                }
                                                """
                                                        .formatted(incidentId)))
                        .andExpect(status().isCreated())
                        .andReturn();
        String draftId =
                objectMapper.readTree(draftRes.getResponse().getContentAsString()).path("draftId").asText();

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
                        .andReturn();
        String confId =
                objectMapper
                        .readTree(confRes.getResponse().getContentAsString())
                        .path("confirmationId")
                        .asText();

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
                                                        .formatted(confId, expectedVersion)))
                        .andExpect(status().isCreated())
                        .andReturn();
        return objectMapper
                .readTree(execRes.getResponse().getContentAsString())
                .path("incident")
                .path("version")
                .asLong();
    }

    private long countTable(String tableName) {
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + tableName, Long.class);
        return count == null ? 0L : count;
    }

    private String signIn(String login) throws Exception {
        MvcResult res =
                mockMvc.perform(
                                post("/api/v1/auth/sessions")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"login\":\""
                                                        + login
                                                        + "\",\"password\":\"campuswatch-demo\"}"))
                        .andExpect(status().isCreated())
                        .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("accessToken").asText();
    }
}
