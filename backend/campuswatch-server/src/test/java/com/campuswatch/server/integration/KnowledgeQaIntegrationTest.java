package com.campuswatch.server.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
 * End-to-end PostgreSQL + Flyway V6 + pgvector integration tests for S05:
 * - R雨 grounded QA with expired historical clause filtering, warning-color separation,
 *   exact clauseVersionId provenance lookup, SSE + disconnect GET recovery, JSON fallback,
 *   and Idempotency-Key replay / conflict handling
 * - R火 missing-campus clarification + parentAnswerId follow-up, insufficient evidence,
 *   and active-clause conflict side-by-side citations
 * - Visibility isolation across students/responders/admins and incident-context admin sharing
 * - Admin-only conflict resolution preserving original answer & citations.
 */
@AutoConfigureMockMvc
class KnowledgeQaIntegrationTest extends AbstractPostgresIntegrationTest {

    private static final String EAST_ID = "11111111-1111-4111-8111-000000000001";
    private static final String WEST_ID = "11111111-1111-4111-8111-000000000002";

    private static final String FLOOD_ACTIVE_MD =
            """
            # 第1章 预警与定级原则

            ## 第1条 预警颜色与事件定级分离
            气象部门或校内发布的暴雨黄色、橙色预警颜色仅用于前期风险提示与定向通知，不能直接替代校园安全事件的风险等级。值班管理员须结合现场积水深度、受影响教学与通行范围核实后人工定级。

            # 第2章 东门低洼区域现场处置

            ## 第2条 东门地下通道积水警戒与抽排
            当东门地下通道或周边低洼路段出现明显积水并影响通行时，值班管理员定级后应至少安排两项必办协同任务：一是在积水两端设置警戒线与绕行北门引导标识；二是调派移动抽水泵清理排水口并持续抽排至恢复安全通行。
            """;

    private static final String FLOOD_EXPIRED_MD =
            """
            # 第1章 历史废止条款

            ## 第1条 旧版自动按暴雨预警颜色定级
            历史废止条款：东门地下通道暴雨积水时直接套用气象预警颜色作为事件高风险定级，无需人工核实。
            """;

    private static final String FIRE_GENERAL_MD =
            """
            # 第1章 教学楼疑似火情初报与断电要求

            ## 第1条 无照片初报与先核实原则
            师生在教学楼发现疑似烟味或焦糊味时，即使未拍摄现场照片，只要提供明确校区、楼宇位置与现象描述即可受理。

            ## 第2条 疑似火情立即切断电源要求
            教学楼发现疑似火情或持续焦糊味时，现场人员应立即切断楼宇总电源并启动楼层疏散广播，防止电气火情扩大。
            """;

    private static final String FIRE_LAB_CONFLICT_MD =
            """
            # 第1章 东校区教学实验楼消防断电补充规定

            ## 第1条 禁止未核实明火前擅自拉闸断电
            东校区教学实验楼发现焦糊味但尚未确认明火前，禁止擅自切断楼宇总电源，须先派微型消防站与设备管理员核实具体回路后再按需分级断电。
            """;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void endToEndGroundedQaSseRecoveryConflictResolutionVisibilityAndExpiredFiltering()
            throws Exception {
        assertFlywayMigrationApplied("6");

        String adminAllToken = signIn("admin.all");
        String adminEastToken = signIn("admin.east");
        String adminWestToken = signIn("admin.west");
        String studentEast1Token = signIn("student.east1");
        String studentWest1Token = signIn("student.west1");
        String responderEastToken = signIn("responder.east1");

        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        // 1. Ingest and approve active R雨 flood plan (EAST) + expired historical version (EAST)
        String floodSourceId =
                createKnowledgeSource(
                        adminEastToken,
                        "S05-FLOOD-" + suffix,
                        "东校区暴雨防汛应急预案-" + suffix,
                        "校园安全保卫处");
        String floodActiveVersionId =
                uploadAndCreateVersion(
                        adminEastToken,
                        floodSourceId,
                        "2026.1",
                        "SPECIFIC_CAMPUSES",
                        List.of(EAST_ID),
                        "2026-01-01T00:00:00Z",
                        null,
                        "flood-active.md",
                        FLOOD_ACTIVE_MD);
        approveVersion(adminEastToken, floodActiveVersionId, "2026-01-01T00:00:00Z", null);

        String floodExpiredVersionId =
                uploadAndCreateVersion(
                        adminEastToken,
                        floodSourceId,
                        "2024.1",
                        "SPECIFIC_CAMPUSES",
                        List.of(EAST_ID),
                        "2024-01-01T00:00:00Z",
                        "2024-12-31T23:59:59Z",
                        "flood-expired.md",
                        FLOOD_EXPIRED_MD);
        approveVersion(
                adminEastToken,
                floodExpiredVersionId,
                "2024-01-01T00:00:00Z",
                "2024-12-31T23:59:59Z");

        // 2. R雨: Student asks via SSE mode -> Location header -> disconnect recovery via GET -> expired clause excluded
        String rainKey = "s05-rain-" + suffix;
        String rainQuestion = "东门地下通道暴雨积水该如何处置？暴雨预警颜色能直接替代风险等级吗？";
        MvcResult sseResult =
                mockMvc.perform(
                                post("/api/v1/knowledge/answers")
                                        .header("Authorization", "Bearer " + studentEast1Token)
                                        .header("Accept", MediaType.TEXT_EVENT_STREAM_VALUE)
                                        .header("Idempotency-Key", rainKey)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                objectMapper.writeValueAsString(
                                                        java.util.Map.of(
                                                                "question", rainQuestion,
                                                                "campusId", EAST_ID,
                                                                "topK", 6))))
                        .andExpect(status().isOk())
                        .andExpect(content().contentType("text/event-stream;charset=utf-8"))
                        .andExpect(header().exists("Location"))
                        .andReturn();

        String location = sseResult.getResponse().getHeader("Location");
        assertThat(location).startsWith("/api/v1/knowledge/answers/");
        String rainAnswerId = location.substring("/api/v1/knowledge/answers/".length());

        String sseBody = sseResult.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(sseBody).contains("event: delta\n");
        assertThat(sseBody).contains("event: done\n");
        assertThat(sseBody).doesNotContain("event: error\n");
        assertThat(sseBody).contains("\"status\":\"ANSWERED\"");

        // Recover full grounded answer via GET
        JsonNode rainAnswer =
                getJson(studentEast1Token, "/api/v1/knowledge/answers/" + rainAnswerId, 200);
        assertThat(rainAnswer.path("status").asText()).isEqualTo("ANSWERED");
        assertThat(rainAnswer.path("citations").isArray()).isTrue();
        assertThat(rainAnswer.path("citations").size()).isGreaterThanOrEqualTo(1);

        // Verify expired 2024.1 clause is NEVER cited and every citation opens cleanly in clause endpoint
        for (JsonNode cit : rainAnswer.path("citations")) {
            assertThat(cit.path("edition").asText()).isNotEqualTo("2024.1");
            assertThat(cit.path("quotedText").asText()).doesNotContain("历史废止条款");
            String clauseVersionId = cit.path("clauseVersionId").asText();
            JsonNode clauseDetail =
                    getJson(
                            studentEast1Token,
                            "/api/v1/knowledge/clauses/" + clauseVersionId,
                            200);
            assertThat(clauseDetail.path("version").path("edition").asText())
                    .isEqualTo(cit.path("edition").asText());
            assertThat(clauseDetail.path("locator").asText())
                    .isEqualTo(cit.path("locator").asText());
        }

        // JSON fallback replay with same Idempotency-Key returns 200 and exact same answerId & citations
        MvcResult jsonReplay =
                mockMvc.perform(
                                post("/api/v1/knowledge/answers")
                                        .header("Authorization", "Bearer " + studentEast1Token)
                                        .header("Accept", MediaType.APPLICATION_JSON_VALUE)
                                        .header("Idempotency-Key", rainKey)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                objectMapper.writeValueAsString(
                                                        java.util.Map.of(
                                                                "question", rainQuestion,
                                                                "campusId", EAST_ID,
                                                                "topK", 6))))
                        .andExpect(status().isOk())
                        .andExpect(header().string("Location", location))
                        .andExpect(jsonPath("$.answerId").value(rainAnswerId))
                        .andExpect(jsonPath("$.status").value("ANSWERED"))
                        .andReturn();
        JsonNode replayBody = objectMapper.readTree(jsonReplay.getResponse().getContentAsString());
        assertThat(replayBody.path("citations").size())
                .isEqualTo(rainAnswer.path("citations").size());

        // Same key + different body -> 409 IDEMPOTENCY_CONFLICT
        mockMvc.perform(
                        post("/api/v1/knowledge/answers")
                                .header("Authorization", "Bearer " + studentEast1Token)
                                .header("Accept", MediaType.APPLICATION_JSON_VALUE)
                                .header("Idempotency-Key", rainKey)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"question\":\"完全不同的问题\",\"campusId\":\"" + EAST_ID + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));

        // Visibility isolation: another student, responder, or admin cannot read studentEast1's general answer -> 404
        mockMvc.perform(
                        get("/api/v1/knowledge/answers/{id}", rainAnswerId)
                                .header("Authorization", "Bearer " + studentWest1Token))
                .andExpect(status().isNotFound());
        mockMvc.perform(
                        get("/api/v1/knowledge/answers/{id}", rainAnswerId)
                                .header("Authorization", "Bearer " + responderEastToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(
                        get("/api/v1/knowledge/answers/{id}", rainAnswerId)
                                .header("Authorization", "Bearer " + adminEastToken))
                .andExpect(status().isNotFound());

        // 3. R火 (a): Missing campus -> NEEDS_CLARIFICATION asking only for campusId, then follow-up answers
        String fireSourceId =
                createKnowledgeSource(
                        adminAllToken,
                        "S05-FIRE-GEN-" + suffix,
                        "教学楼通用消防应急预案-" + suffix,
                        "校园消防安全委员会");
        String fireGenVersionId =
                uploadAndCreateVersion(
                        adminAllToken,
                        fireSourceId,
                        "2026.1",
                        "ALL_CAMPUSES",
                        List.of(),
                        "2026-01-01T00:00:00Z",
                        null,
                        "fire-general.md",
                        FIRE_GENERAL_MD);
        approveVersion(adminAllToken, fireGenVersionId, "2026-01-01T00:00:00Z", null);

        MvcResult missingCampusRes =
                mockMvc.perform(
                                post("/api/v1/knowledge/answers")
                                        .header("Authorization", "Bearer " + studentEast1Token)
                                        .header("Accept", MediaType.APPLICATION_JSON_VALUE)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"question\":\"教学楼闻到烟味没有照片可以初报吗？\"}"))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.status").value("NEEDS_CLARIFICATION"))
                        .andExpect(jsonPath("$.missingFacts[0].field").value("campusId"))
                        .andExpect(jsonPath("$.citations").isEmpty())
                        .andReturn();
        String clarifAnswerId =
                objectMapper
                        .readTree(missingCampusRes.getResponse().getContentAsString())
                        .path("answerId")
                        .asText();

        // Follow-up supplying campusId via parentAnswerId resolves cleanly to ANSWERED
        mockMvc.perform(
                        post("/api/v1/knowledge/answers")
                                .header("Authorization", "Bearer " + studentEast1Token)
                                .header("Accept", MediaType.APPLICATION_JSON_VALUE)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        objectMapper.writeValueAsString(
                                                java.util.Map.of(
                                                        "question",
                                                        "确认是在西校区第三教学楼2楼，无照片能上报吗？",
                                                        "campusId",
                                                        WEST_ID,
                                                        "parentAnswerId",
                                                        clarifAnswerId))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ANSWERED"))
                .andExpect(jsonPath("$.parentAnswerId").value(clarifAnswerId))
                .andExpect(jsonPath("$.citations[0].clauseKey").value("ART-1"));

        // 4. R火 (b): No applicable clause -> INSUFFICIENT_EVIDENCE
        mockMvc.perform(
                        post("/api/v1/knowledge/answers")
                                .header("Authorization", "Bearer " + studentWest1Token)
                                .header("Accept", MediaType.APPLICATION_JSON_VALUE)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        objectMapper.writeValueAsString(
                                                java.util.Map.of(
                                                        "question",
                                                        "校园无人机航拍申请需要提前几天报备审批？",
                                                        "campusId",
                                                        WEST_ID))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("INSUFFICIENT_EVIDENCE"))
                .andExpect(jsonPath("$.citations").isEmpty());

        // 5. R火 (c): Conflicting active clauses in EAST + Incident context visibility + Admin resolution
        String labConflictSourceId =
                createKnowledgeSource(
                        adminEastToken,
                        "S05-FIRE-LAB-" + suffix,
                        "东校区教学实验楼消防补充规定-" + suffix,
                        "实验室与设备管理处");
        String labConflictVersionId =
                uploadAndCreateVersion(
                        adminEastToken,
                        labConflictSourceId,
                        "2026.1",
                        "SPECIFIC_CAMPUSES",
                        List.of(EAST_ID),
                        "2026-01-01T00:00:00Z",
                        null,
                        "fire-lab-conflict.md",
                        FIRE_LAB_CONFLICT_MD);
        approveVersion(adminEastToken, labConflictVersionId, "2026-01-01T00:00:00Z", null);

        // Create an EAST report and accept it into an EAST incident to test incident-context sharing
        String reportId = createReport(studentEast1Token, EAST_ID, "三教实验楼302", "走廊闻到焦糊味无明火");
        String incidentId = acceptReportAsNewIncident(adminAllToken, reportId);

        MvcResult conflictRes =
                mockMvc.perform(
                                post("/api/v1/knowledge/answers")
                                        .header("Authorization", "Bearer " + adminAllToken)
                                        .header("Accept", MediaType.APPLICATION_JSON_VALUE)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                objectMapper.writeValueAsString(
                                                        java.util.Map.of(
                                                                "question",
                                                                "东校区教学实验楼闻到焦糊味但尚未确认明火，是否应立即切断楼宇总电源？",
                                                                "contextType",
                                                                "INCIDENT",
                                                                "contextId",
                                                                incidentId,
                                                                "topK",
                                                                8))))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.status").value("CONFLICT"))
                        .andExpect(jsonPath("$.conflictGroups[0].clauseVersionIds.length()").value(2))
                        .andReturn();

        JsonNode conflictJson = objectMapper.readTree(conflictRes.getResponse().getContentAsString());
        String conflictAnswerId = conflictJson.path("answerId").asText();
        String adoptedClauseVersionId =
                conflictJson.path("citations").get(1).path("clauseVersionId").asText();

        // admin.west has NO grant on EAST incident -> 404 on GET and POST /resolutions
        mockMvc.perform(
                        get("/api/v1/knowledge/answers/{id}", conflictAnswerId)
                                .header("Authorization", "Bearer " + adminWestToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(
                        post("/api/v1/knowledge/answers/{id}/resolutions", conflictAnswerId)
                                .header("Authorization", "Bearer " + adminWestToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        objectMapper.writeValueAsString(
                                                java.util.Map.of(
                                                        "adoptedClauseVersionIds",
                                                        List.of(adoptedClauseVersionId),
                                                        "reason",
                                                        "越权西校区管理员尝试采信"))))
                .andExpect(status().isNotFound());

        // Student cannot resolve -> 403
        mockMvc.perform(
                        post("/api/v1/knowledge/answers/{id}/resolutions", conflictAnswerId)
                                .header("Authorization", "Bearer " + studentEast1Token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        objectMapper.writeValueAsString(
                                                java.util.Map.of(
                                                        "adoptedClauseVersionIds",
                                                        List.of(adoptedClauseVersionId),
                                                        "reason",
                                                        "学生尝试采信"))))
                .andExpect(status().isForbidden());

        // admin.east HAS grant on EAST incident -> can GET and record conflict resolution
        mockMvc.perform(
                        get("/api/v1/knowledge/answers/{id}", conflictAnswerId)
                                .header("Authorization", "Bearer " + adminEastToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFLICT"));

        String resKey = "s05-res-" + suffix;
        mockMvc.perform(
                        post("/api/v1/knowledge/answers/{id}/resolutions", conflictAnswerId)
                                .header("Authorization", "Bearer " + adminEastToken)
                                .header("Idempotency-Key", resKey)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        objectMapper.writeValueAsString(
                                                java.util.Map.of(
                                                        "adoptedClauseVersionIds",
                                                        List.of(adoptedClauseVersionId),
                                                        "reason",
                                                        "现场尚未见明火且含精密实验设备，采信实验楼补充规定先核实回路。"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.adoptedClauseVersionIds[0]").value(adoptedClauseVersionId));

        // Original answer remains CONFLICT with both citations preserved + appended resolution visible
        JsonNode afterResolution =
                getJson(adminEastToken, "/api/v1/knowledge/answers/" + conflictAnswerId, 200);
        assertThat(afterResolution.path("status").asText()).isEqualTo("CONFLICT");
        assertThat(afterResolution.path("citations").size()).isEqualTo(2);
        assertThat(afterResolution.path("resolutions").size()).isEqualTo(1);
        assertThat(afterResolution.path("resolutions").get(0).path("reason").asText())
                .contains("实验楼补充规定");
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
        return objectMapper
                .readTree(res.getResponse().getContentAsString())
                .path("accessToken")
                .asText();
    }

    private String createKnowledgeSource(
            String token, String code, String title, String publisher) throws Exception {
        MvcResult res =
                mockMvc.perform(
                                post("/api/v1/knowledge/sources")
                                        .header("Authorization", "Bearer " + token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                objectMapper.writeValueAsString(
                                                        java.util.Map.of(
                                                                "sourceCode", code,
                                                                "title", title,
                                                                "publisher", publisher,
                                                                "publicOrigin", "S05 集成测试公开资料"))))
                        .andExpect(status().isCreated())
                        .andReturn();
        return objectMapper
                .readTree(res.getResponse().getContentAsString())
                .path("sourceId")
                .asText();
    }

    private String uploadAndCreateVersion(
            String token,
            String sourceId,
            String edition,
            String scopeType,
            List<String> campusIds,
            String validFrom,
            String validUntil,
            String filename,
            String markdown)
            throws Exception {
        MockMultipartFile file =
                new MockMultipartFile(
                        "file",
                        filename,
                        "text/markdown",
                        markdown.getBytes(StandardCharsets.UTF_8));
        MvcResult uploadRes =
                mockMvc.perform(
                                multipart("/api/v1/files")
                                        .file(file)
                                        .param("purpose", "KNOWLEDGE_SOURCE")
                                        .header("Authorization", "Bearer " + token))
                        .andExpect(status().isCreated())
                        .andReturn();
        String fileId =
                objectMapper
                        .readTree(uploadRes.getResponse().getContentAsString())
                        .path("fileId")
                        .asText();

        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("edition", edition);
        body.put("fileId", fileId);
        body.put("scopeType", scopeType);
        body.put("campusIds", campusIds);
        body.put("validFrom", validFrom);
        if (validUntil != null) {
            body.put("validUntil", validUntil);
        }

        MvcResult verRes =
                mockMvc.perform(
                                post("/api/v1/knowledge/sources/{id}/versions", sourceId)
                                        .header("Authorization", "Bearer " + token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(objectMapper.writeValueAsString(body)))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.indexStatus").value("READY"))
                        .andReturn();
        return objectMapper
                .readTree(verRes.getResponse().getContentAsString())
                .path("versionId")
                .asText();
    }

    private void approveVersion(
            String token, String versionId, String validFrom, String validUntil) throws Exception {
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("decision", "APPROVE");
        body.put("expectedVersion", 1);
        body.put("reason", "S05 测试审核启用");
        body.put("validFrom", validFrom);
        if (validUntil != null) {
            body.put("validUntil", validUntil);
        }
        mockMvc.perform(
                        post("/api/v1/knowledge/versions/{id}/reviews", versionId)
                                .header("Authorization", "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    private String createReport(
            String token, String campusId, String location, String description) throws Exception {
        MvcResult res =
                mockMvc.perform(
                                post("/api/v1/reports")
                                        .header("Authorization", "Bearer " + token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                objectMapper.writeValueAsString(
                                                        java.util.Map.of(
                                                                "occurredCampusId", campusId,
                                                                "location", location,
                                                                "description", description))))
                        .andExpect(status().isCreated())
                        .andReturn();
        return objectMapper
                .readTree(res.getResponse().getContentAsString())
                .path("reportId")
                .asText();
    }

    private String acceptReportAsNewIncident(String adminToken, String reportId) throws Exception {
        MvcResult res =
                mockMvc.perform(
                                post("/api/v1/reports/{id}/reviews", reportId)
                                        .header("Authorization", "Bearer " + adminToken)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"decision\":\"ACCEPT_NEW_INCIDENT\",\"expectedVersion\":1,\"reason\":\"S05 关联事件受理\"}"))
                        .andExpect(status().isOk())
                        .andReturn();
        return objectMapper
                .readTree(res.getResponse().getContentAsString())
                .path("incident")
                .path("incidentId")
                .asText();
    }

    private JsonNode getJson(String token, String path, int expectedStatus) throws Exception {
        MvcResult res =
                mockMvc.perform(get(path).header("Authorization", "Bearer " + token))
                        .andExpect(status().is(expectedStatus))
                        .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
