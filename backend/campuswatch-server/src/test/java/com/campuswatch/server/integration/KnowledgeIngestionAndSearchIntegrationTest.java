package com.campuswatch.server.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
 * End-to-end PostgreSQL + Flyway V4 + pgvector integration tests for S03:
 * - Controlled file upload & relationship/campus-scoped download permissions
 * - Public flood (EAST) & fire (ALL_CAMPUSES) preplan ingestion, parsing, deterministic chunking, pgvector search
 * - Filtering of DRAFT, FAILED, WITHDRAWN, expired, and out-of-scope versions
 * - Idempotent re-indexing without duplicate chunks or vector_store rows
 * - Simulated PARSE_DOCUMENT failure diagnosis while keeping existing ACTIVE version searchable
 * - Cross-campus isolation for single-campus admins, responders, and staging files.
 */
@AutoConfigureMockMvc
class KnowledgeIngestionAndSearchIntegrationTest extends AbstractPostgresIntegrationTest {

    private static final String EAST_ID = "11111111-1111-4111-8111-000000000001";
    private static final String WEST_ID = "11111111-1111-4111-8111-000000000002";

    private static final String FLOOD_PLAN_MD =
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
            # 第1章 历史旧版条款

            ## 第1条 旧版自动按预警颜色定级
            历史旧版曾按气象预警颜色直接套用校内风险等级，本条款已废止，不再适用于现行东门地下通道暴雨积水处置。
            """;

    private static final String FIRE_PLAN_MD =
            """
            # 第1章 疑似火情初报与信息核实

            ## 第1条 无照片初报与先核实原则
            师生在教学楼发现疑似烟味、异响或火情隐患时，即使未拍摄现场照片，只要提供明确校区、楼宇位置与现象描述即可受理。

            ## 第2条 核实排除后的零任务结案口径
            经现场人工核实确认为设备蒸汽、误报或其他非火情因素且无后续隐患的，管理员须留存核实材料、明确结论与无需派发协同任务的理由，经人工确认后可零任务结案。
            """;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void fullKnowledgeIngestionScopeFilteringRetryAndCrossCampusPermissions() throws Exception {
        assertFlywayMigrationApplied("4");

        String adminAllToken = signIn("admin.all");
        String adminEastToken = signIn("admin.east");
        String adminWestToken = signIn("admin.west");
        String studentEastToken = signIn("student.east1");
        String studentWestToken = signIn("student.west1");
        String responderWestToken = signIn("responder.west1");

        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String floodCode = "FLOOD-EAST-" + suffix;
        String fireCode = "FIRE-ALL-" + suffix;

        // 1. Upload flood preplan file with Idempotency-Key (replay returns 200 & same fileId; diff content returns 409)
        String fileKey = "s03-upload-" + suffix;
        String floodFileId =
                uploadKnowledgeFile(
                        adminEastToken, "east-flood-2026.md", "text/markdown", FLOOD_PLAN_MD, fileKey, 201);
        String replayedFileId =
                uploadKnowledgeFile(
                        adminEastToken, "east-flood-2026.md", "text/markdown", FLOOD_PLAN_MD, fileKey, 200);
        assertThat(replayedFileId).isEqualTo(floodFileId);

        MockMultipartFile diffFile =
                new MockMultipartFile(
                        "file",
                        "east-flood-2026.md",
                        "text/markdown",
                        "# 不同内容\n正文".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(
                        multipart("/api/v1/files")
                                .file(diffFile)
                                .param("purpose", "KNOWLEDGE_SOURCE")
                                .header("Authorization", "Bearer " + adminEastToken)
                                .header("Idempotency-Key", fileKey))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));

        // Staging file before being linked to an ACTIVE version: uploader can download, student/west admin get 404
        mockMvc.perform(
                        get("/api/v1/files/{fileId}", floodFileId)
                                .header("Authorization", "Bearer " + adminEastToken))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
        mockMvc.perform(
                        get("/api/v1/files/{fileId}", floodFileId)
                                .header("Authorization", "Bearer " + studentEastToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(
                        get("/api/v1/files/{fileId}", floodFileId)
                                .header("Authorization", "Bearer " + adminWestToken))
                .andExpect(status().isNotFound());

        // 2. Register flood source & create DRAFT version v2026.1 for EAST only
        String floodSourceId =
                createSource(adminEastToken, floodCode, "东校区暴雨防汛应急预案", "校园安全保卫处");

        // Single-campus admin.east cannot create ALL_CAMPUSES or WEST-scoped version -> 403
        mockMvc.perform(
                        post("/api/v1/knowledge/sources/{sourceId}/versions", floodSourceId)
                                .header("Authorization", "Bearer " + adminEastToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "edition": "2026.forbidden",
                                          "fileId": "%s",
                                          "scopeType": "ALL_CAMPUSES"
                                        }
                                        """
                                                .formatted(floodFileId)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        JsonNode floodV1 =
                createVersion(
                        adminEastToken,
                        floodSourceId,
                        """
                        {
                          "edition": "2026.1",
                          "fileId": "%s",
                          "scopeType": "SPECIFIC_CAMPUSES",
                          "campusIds": ["%s"],
                          "validFrom": "2026-01-01T00:00:00Z",
                          "changeSummary": "2026东校区防汛初版"
                        }
                        """
                                .formatted(floodFileId, EAST_ID));
        String floodV1Id = floodV1.path("versionId").asText();
        assertThat(floodV1.path("status").asText()).isEqualTo("DRAFT");
        assertThat(floodV1.path("indexStatus").asText()).isEqualTo("READY");
        assertThat(floodV1.path("clauseCount").asInt()).isEqualTo(2);
        String art2ClauseVersionId = floodV1.path("clauses").get(1).path("clauseVersionId").asText();

        // While DRAFT: MUST NOT appear in search, and student cannot open clause or download file
        mockMvc.perform(
                        post("/api/v1/knowledge/search")
                                .header("Authorization", "Bearer " + studentEastToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "query": "东门地下通道积水警戒与抽排",
                                          "sourceId": "%s",
                                          "topK": 5
                                        }
                                        """
                                                .formatted(floodSourceId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));

        mockMvc.perform(
                        get("/api/v1/knowledge/clauses/{id}", art2ClauseVersionId)
                                .header("Authorization", "Bearer " + studentEastToken))
                .andExpect(status().isNotFound());

        // 3. Approve v2026.1 -> ACTIVE, and also ingest + approve an EXPIRED 2024.0 version
        mockMvc.perform(
                        post("/api/v1/knowledge/versions/{versionId}/reviews", floodV1Id)
                                .header("Authorization", "Bearer " + adminEastToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "decision": "APPROVE",
                                          "expectedVersion": 1,
                                          "reason": "核对东校区防汛预案无误，准予启用"
                                        }
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.version").value(2));

        String expiredFileId =
                uploadKnowledgeFile(
                        adminEastToken,
                        "east-flood-2024.md",
                        "text/markdown",
                        FLOOD_EXPIRED_MD,
                        null,
                        201);
        JsonNode expiredV =
                createVersion(
                        adminEastToken,
                        floodSourceId,
                        """
                        {
                          "edition": "2024.0",
                          "fileId": "%s",
                          "scopeType": "SPECIFIC_CAMPUSES",
                          "campusIds": ["%s"],
                          "validFrom": "2024-01-01T00:00:00Z",
                          "validUntil": "2025-12-31T00:00:00Z",
                          "changeSummary": "历史过期版本"
                        }
                        """
                                .formatted(expiredFileId, EAST_ID));
        String expiredVId = expiredV.path("versionId").asText();
        mockMvc.perform(
                        post("/api/v1/knowledge/versions/{versionId}/reviews", expiredVId)
                                .header("Authorization", "Bearer " + adminEastToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "decision": "APPROVE",
                                          "expectedVersion": 1,
                                          "reason": "补录历史已过期版本供归档"
                                        }
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // 4. Retry indexing same version twice -> ZERO duplicate chunks and ZERO duplicate vector_store rows
        List<UUID> chunkIdsBefore = queryChunkIds(UUID.fromString(floodV1Id));
        int vectorRowsBefore = countVectorRowsForVersion(UUID.fromString(floodV1Id));
        assertThat(chunkIdsBefore).isNotEmpty();
        assertThat(vectorRowsBefore).isEqualTo(chunkIdsBefore.size());

        mockMvc.perform(
                        post("/api/v1/knowledge/versions/{versionId}/index-attempts", floodV1Id)
                                .header("Authorization", "Bearer " + adminEastToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.indexStatus").value("READY"))
                .andExpect(jsonPath("$.indexAttemptCount").value(2));

        List<UUID> chunkIdsAfter = queryChunkIds(UUID.fromString(floodV1Id));
        int vectorRowsAfter = countVectorRowsForVersion(UUID.fromString(floodV1Id));
        assertThat(chunkIdsAfter).containsExactlyElementsOf(chunkIdsBefore);
        assertThat(vectorRowsAfter).isEqualTo(vectorRowsBefore);

        // 5. Simulate indexing failure (scanned PDF with no text streams -> PARSE_DOCUMENT) on v2026.2
        byte[] unreadablePdf =
                "%PDF-1.7\n1 0 obj << /Type /Catalog >> endobj\n%%EOF"
                        .getBytes(StandardCharsets.US_ASCII);
        MockMultipartFile pdfPart =
                new MockMultipartFile("file", "scanned-flood-v2.pdf", "application/pdf", unreadablePdf);
        MvcResult pdfUploadRes =
                mockMvc.perform(
                                multipart("/api/v1/files")
                                        .file(pdfPart)
                                        .param("purpose", "KNOWLEDGE_SOURCE")
                                        .header("Authorization", "Bearer " + adminEastToken))
                        .andExpect(status().isCreated())
                        .andReturn();
        String badPdfFileId =
                objectMapper
                        .readTree(pdfUploadRes.getResponse().getContentAsString())
                        .path("fileId")
                        .asText();

        JsonNode failedV2 =
                createVersion(
                        adminEastToken,
                        floodSourceId,
                        """
                        {
                          "edition": "2026.2",
                          "fileId": "%s",
                          "scopeType": "SPECIFIC_CAMPUSES",
                          "campusIds": ["%s"]
                        }
                        """
                                .formatted(badPdfFileId, EAST_ID));
        String failedV2Id = failedV2.path("versionId").asText();
        assertThat(failedV2.path("indexStatus").asText()).isEqualTo("FAILED");
        assertThat(failedV2.path("failureStep").asText()).isEqualTo("PARSE_DOCUMENT");
        assertThat(failedV2.path("indexAttemptCount").asInt()).isEqualTo(1);

        // Attempting to approve unready version returns 409 INDEX_NOT_READY
        mockMvc.perform(
                        post("/api/v1/knowledge/versions/{versionId}/reviews", failedV2Id)
                                .header("Authorization", "Bearer " + adminEastToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "decision": "APPROVE",
                                          "expectedVersion": 1,
                                          "reason": "尝试启用失败版本"
                                        }
                                        """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INDEX_NOT_READY"));

        // Retry same failed version increments indexAttemptCount and keeps failureStep diagnosable
        mockMvc.perform(
                        post("/api/v1/knowledge/versions/{versionId}/index-attempts", failedV2Id)
                                .header("Authorization", "Bearer " + adminEastToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.indexStatus").value("FAILED"))
                .andExpect(jsonPath("$.failureStep").value("PARSE_DOCUMENT"))
                .andExpect(jsonPath("$.indexAttemptCount").value(2));

        // 6. Meanwhile, existing ACTIVE v2026.1 stays searchable for EAST, and expired 2024.0 is filtered out!
        mockMvc.perform(
                        post("/api/v1/knowledge/search")
                                .header("Authorization", "Bearer " + studentEastToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "query": "东门地下通道暴雨积水警戒与抽排",
                                          "sourceId": "%s",
                                          "topK": 5
                                        }
                                        """
                                                .formatted(floodSourceId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].edition").value("2026.1"))
                .andExpect(jsonPath("$.items[0].clauseKey").value("ART-2"))
                .andExpect(jsonPath("$.items[*].edition", not(hasItem("2024.0"))))
                .andExpect(jsonPath("$.items[*].edition", not(hasItem("2026.2"))));

        // Student can open clause detail & download active public preplan file
        mockMvc.perform(
                        get("/api/v1/knowledge/clauses/{id}", art2ClauseVersionId)
                                .header("Authorization", "Bearer " + studentEastToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clauseKey").value("ART-2"))
                .andExpect(jsonPath("$.prevClause.clauseKey").value("ART-1"))
                .andExpect(jsonPath("$.version.edition").value("2026.1"));

        mockMvc.perform(
                        get("/api/v1/files/{fileId}", floodFileId)
                                .header("Authorization", "Bearer " + studentEastToken))
                .andExpect(status().isOk());

        // 7. Ingest ALL_CAMPUSES fire preplan via admin.all
        String fireFileId =
                uploadKnowledgeFile(
                        adminAllToken, "campus-fire-2026.md", "text/markdown", FIRE_PLAN_MD, null, 201);
        String fireSourceId =
                createSource(adminAllToken, fireCode, "校园教学楼消防安全与疑似火情核实预案", "校园消防安全委员会");
        JsonNode fireV1 =
                createVersion(
                        adminAllToken,
                        fireSourceId,
                        """
                        {
                          "edition": "2026.1",
                          "fileId": "%s",
                          "scopeType": "ALL_CAMPUSES",
                          "validFrom": "2026-01-01T00:00:00Z"
                        }
                        """
                                .formatted(fireFileId));
        String fireV1Id = fireV1.path("versionId").asText();

        // admin.east cannot approve ALL_CAMPUSES version -> 403 FORBIDDEN
        mockMvc.perform(
                        post("/api/v1/knowledge/versions/{versionId}/reviews", fireV1Id)
                                .header("Authorization", "Bearer " + adminEastToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "decision": "APPROVE",
                                          "expectedVersion": 1,
                                          "reason": "单校区管理员尝试审核全校版本"
                                        }
                                        """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(
                        post("/api/v1/knowledge/versions/{versionId}/reviews", fireV1Id)
                                .header("Authorization", "Bearer " + adminAllToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "decision": "APPROVE",
                                          "expectedVersion": 1,
                                          "reason": "双校区管理员审核通过全校消防预案"
                                        }
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // 8. Cross-campus filtering & download isolation checks
        // student.west1 (default WEST) sees ALL_CAMPUSES fire plan, NEVER sees EAST-only flood plan
        mockMvc.perform(
                        post("/api/v1/knowledge/search")
                                .header("Authorization", "Bearer " + studentWestToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"query\":\"教学楼疑似烟味无照片初报\",\"topK\":5}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].sourceCode", hasItem(fireCode)))
                .andExpect(jsonPath("$.items[*].sourceCode", not(hasItem(floodCode))));

        mockMvc.perform(
                        post("/api/v1/knowledge/search")
                                .header("Authorization", "Bearer " + studentWestToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "query": "东门地下通道暴雨积水",
                                          "sourceId": "%s",
                                          "topK": 5
                                        }
                                        """
                                                .formatted(floodSourceId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));

        // admin.west & responder.west1 cannot query EAST (403) and cannot view/download EAST-only objects (404)
        mockMvc.perform(
                        post("/api/v1/knowledge/search")
                                .header("Authorization", "Bearer " + adminWestToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"query":"积水","campusId":"%s"}
                                        """
                                                .formatted(EAST_ID)))
                .andExpect(status().isForbidden());
        mockMvc.perform(
                        get("/api/v1/knowledge/versions/{id}", floodV1Id)
                                .header("Authorization", "Bearer " + adminWestToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(
                        get("/api/v1/knowledge/clauses/{id}", art2ClauseVersionId)
                                .header("Authorization", "Bearer " + adminWestToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(
                        get("/api/v1/files/{id}", floodFileId)
                                .header("Authorization", "Bearer " + adminWestToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(
                        post("/api/v1/knowledge/search")
                                .header("Authorization", "Bearer " + responderWestToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"query":"积水","campusId":"%s"}
                                        """
                                                .formatted(EAST_ID)))
                .andExpect(status().isForbidden());
        mockMvc.perform(
                        get("/api/v1/knowledge/clauses/{id}", art2ClauseVersionId)
                                .header("Authorization", "Bearer " + responderWestToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(
                        get("/api/v1/files/{id}", floodFileId)
                                .header("Authorization", "Bearer " + responderWestToken))
                .andExpect(status().isNotFound());

        // Staging report attachment is visible only to uploader
        MockMultipartFile reportNote =
                new MockMultipartFile(
                        "file",
                        "site-note.txt",
                        "text/plain",
                        "东门地下通道积水记录".getBytes(StandardCharsets.UTF_8));
        MvcResult reportFileRes =
                mockMvc.perform(
                                multipart("/api/v1/files")
                                        .file(reportNote)
                                        .param("purpose", "REPORT_ATTACHMENT")
                                        .header("Authorization", "Bearer " + studentEastToken))
                        .andExpect(status().isCreated())
                        .andReturn();
        String reportFileId =
                objectMapper
                        .readTree(reportFileRes.getResponse().getContentAsString())
                        .path("fileId")
                        .asText();
        mockMvc.perform(
                        get("/api/v1/files/{id}", reportFileId)
                                .header("Authorization", "Bearer " + studentEastToken))
                .andExpect(status().isOk());
        mockMvc.perform(
                        get("/api/v1/files/{id}", reportFileId)
                                .header("Authorization", "Bearer " + studentWestToken))
                .andExpect(status().isNotFound());

        // 9. Withdraw floodV1 -> excluded from search and student access, still readable by admin.east
        mockMvc.perform(
                        post("/api/v1/knowledge/versions/{versionId}/reviews", floodV1Id)
                                .header("Authorization", "Bearer " + adminEastToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "decision": "WITHDRAW",
                                          "expectedVersion": 2,
                                          "reason": "预案改版撤回旧版本"
                                        }
                                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WITHDRAWN"));

        mockMvc.perform(
                        post("/api/v1/knowledge/search")
                                .header("Authorization", "Bearer " + studentEastToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"query":"东门地下通道积水警戒与抽排","sourceId":"%s"}
                                        """
                                                .formatted(floodSourceId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));

        mockMvc.perform(
                        get("/api/v1/knowledge/clauses/{id}", art2ClauseVersionId)
                                .header("Authorization", "Bearer " + studentEastToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(
                        get("/api/v1/knowledge/clauses/{id}", art2ClauseVersionId)
                                .header("Authorization", "Bearer " + adminEastToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.withdrawnAt").isNotEmpty());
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
                                                        .formatted(login)))
                        .andExpect(status().isCreated())
                        .andReturn();
        return objectMapper
                .readTree(result.getResponse().getContentAsString())
                .path("accessToken")
                .asText();
    }

    private String uploadKnowledgeFile(
            String token,
            String filename,
            String mediaType,
            String textContent,
            String idempotencyKey,
            int expectedStatus)
            throws Exception {
        MockMultipartFile file =
                new MockMultipartFile(
                        "file", filename, mediaType, textContent.getBytes(StandardCharsets.UTF_8));
        var req =
                multipart("/api/v1/files")
                        .file(file)
                        .param("purpose", "KNOWLEDGE_SOURCE")
                        .header("Authorization", "Bearer " + token);
        if (idempotencyKey != null) {
            req.header("Idempotency-Key", idempotencyKey);
        }
        MvcResult res = mockMvc.perform(req).andExpect(status().is(expectedStatus)).andReturn();
        return objectMapper
                .readTree(res.getResponse().getContentAsString())
                .path("fileId")
                .asText();
    }

    private String createSource(String token, String code, String title, String publisher)
            throws Exception {
        MvcResult res =
                mockMvc.perform(
                                post("/api/v1/knowledge/sources")
                                        .header("Authorization", "Bearer " + token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "sourceCode": "%s",
                                                  "title": "%s",
                                                  "publisher": "%s",
                                                  "publicOrigin": "校务公开栏 · S03 集成测试"
                                                }
                                                """
                                                        .formatted(code, title, publisher)))
                        .andExpect(status().isCreated())
                        .andReturn();
        return objectMapper
                .readTree(res.getResponse().getContentAsString())
                .path("sourceId")
                .asText();
    }

    private JsonNode createVersion(String token, String sourceId, String body) throws Exception {
        MvcResult res =
                mockMvc.perform(
                                post("/api/v1/knowledge/sources/{sourceId}/versions", sourceId)
                                        .header("Authorization", "Bearer " + token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body))
                        .andExpect(status().isCreated())
                        .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private List<UUID> queryChunkIds(UUID versionId) {
        return jdbcTemplate.query(
                """
                SELECT ck.id
                FROM kb_chunk ck
                INNER JOIN kb_clause_version cv ON cv.id = ck.clause_version_id
                WHERE cv.version_id = ?
                ORDER BY ck.id ASC
                """,
                (rs, rowNum) -> UUID.fromString(rs.getString(1)),
                versionId);
    }

    private int countVectorRowsForVersion(UUID versionId) {
        Integer count =
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM public.vector_store vs
                        INNER JOIN kb_chunk ck ON ck.id = vs.id
                        INNER JOIN kb_clause_version cv ON cv.id = ck.clause_version_id
                        WHERE cv.version_id = ?
                        """,
                        Integer.class,
                        versionId);
        return count == null ? 0 : count;
    }
}
