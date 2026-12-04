package com.campuswatch.module.knowledge;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campuswatch.framework.common.file.FileSecurityValidator;
import com.campuswatch.framework.common.file.FileValidationException;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.config.WebFrameworkAutoConfiguration;
import com.campuswatch.framework.web.security.SessionAuthenticator;
import com.campuswatch.module.file.controller.FileAssetController;
import com.campuswatch.module.file.controller.vo.FileAssetResponse;
import com.campuswatch.module.file.service.FileAssetService;
import com.campuswatch.module.file.service.FileAssetSnapshot;
import com.campuswatch.module.file.service.FileDownloadPayload;
import com.campuswatch.module.file.service.FilePurpose;
import com.campuswatch.module.file.service.FileUploadResult;
import com.campuswatch.module.knowledge.controller.KnowledgeSearchController;
import com.campuswatch.module.knowledge.controller.KnowledgeSourceController;
import com.campuswatch.module.knowledge.controller.KnowledgeVersionController;
import com.campuswatch.module.knowledge.controller.vo.CampusRefVO;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeClauseDetailResponse;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSearchHitVO;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSearchResponse;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSourceListResponse;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSourceVO;
import com.campuswatch.module.knowledge.service.KnowledgeManagementService;
import com.campuswatch.module.knowledge.service.KnowledgeSearchService;
import java.nio.charset.StandardCharsets;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest({
    FileAssetController.class,
    KnowledgeSourceController.class,
    KnowledgeVersionController.class,
    KnowledgeSearchController.class
})
@Import(WebFrameworkAutoConfiguration.class)
class KnowledgeAndFileControllerTest {

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final UUID ADMIN_ID = UUID.fromString("22222222-2222-4222-8222-000000000002");
    private static final UUID FILE_ID = UUID.fromString("33333333-3333-4333-8333-000000000001");
    private static final UUID SOURCE_ID = UUID.fromString("44444444-4444-4444-8444-000000000001");
    private static final UUID VERSION_ID = UUID.fromString("55555555-5555-4555-8555-000000000001");
    private static final UUID CLAUSE_VER_ID =
            UUID.fromString("66666666-6666-4666-8666-000000000001");
    private static final UUID CLAUSE_ID = UUID.fromString("77777777-7777-4777-8777-000000000001");
    private static final UUID CHUNK_ID = UUID.fromString("88888888-8888-4888-8888-000000000001");
    private static final Instant NOW = Instant.parse("2026-12-05T08:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SessionAuthenticator sessionAuthenticator;

    @MockitoBean
    private FileAssetService fileAssetService;

    @MockitoBean
    private KnowledgeManagementService managementService;

    @MockitoBean
    private KnowledgeSearchService searchService;

    private AuthenticatedActor mockAdmin() {
        AuthenticatedActor actor =
                new AuthenticatedActor(
                        ADMIN_ID,
                        "admin.east",
                        "李华",
                        ActorRole.DUTY_ADMIN,
                        EAST_ID,
                        Set.of(EAST_ID),
                        UUID.randomUUID(),
                        NOW.plusSeconds(3600));
        when(sessionAuthenticator.authenticate("admin-token")).thenReturn(Optional.of(actor));
        return actor;
    }

    @Test
    void uploadAndDownloadControlledFileReturnsExpectedHeadersAndValidatesErrors()
            throws Exception {
        mockAdmin();
        byte[] mdBytes = "# 第1章 防汛\n## 第1条 警戒\n设置警戒线。\n".getBytes(StandardCharsets.UTF_8);

        when(fileAssetService.uploadFile(
                        any(),
                        eq("KNOWLEDGE_SOURCE"),
                        eq("flood.md"),
                        eq("text/markdown"),
                        any(),
                        eq("upload-key-1")))
                .thenReturn(
                        new FileUploadResult(
                                new FileAssetResponse(
                                        FILE_ID,
                                        ADMIN_ID,
                                        "KNOWLEDGE_SOURCE",
                                        "flood.md",
                                        "text/markdown",
                                        mdBytes.length,
                                        "a".repeat(64),
                                        "PASSED",
                                        NOW),
                                false));

        MockMultipartFile filePart =
                new MockMultipartFile("file", "flood.md", "text/markdown", mdBytes);

        mockMvc.perform(
                        multipart("/api/v1/files")
                                .file(filePart)
                                .param("purpose", "KNOWLEDGE_SOURCE")
                                .header("Authorization", "Bearer admin-token")
                                .header("Idempotency-Key", "upload-key-1"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.fileId").value(FILE_ID.toString()))
                .andExpect(jsonPath("$.validationStatus").value("PASSED"));

        when(fileAssetService.downloadFile(any(), eq(FILE_ID)))
                .thenReturn(
                        new FileDownloadPayload(
                                new FileAssetSnapshot(
                                        FILE_ID,
                                        ADMIN_ID,
                                        FilePurpose.KNOWLEDGE_SOURCE,
                                        "flood.md",
                                        "text/markdown",
                                        mdBytes.length,
                                        "a".repeat(64),
                                        "PASSED",
                                        NOW),
                                mdBytes));

        mockMvc.perform(
                        get("/api/v1/files/{fileId}", FILE_ID)
                                .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("ETag", "\"" + "a".repeat(64) + "\""))
                .andExpect(content().bytes(mdBytes));

        // Signature mismatch mapped cleanly to 422 envelope
        when(fileAssetService.uploadFile(
                        any(), eq("KNOWLEDGE_SOURCE"), eq("fake.pdf"), eq("application/pdf"), any(), any()))
                .thenThrow(
                        new FileValidationException(
                                FileSecurityValidator.CODE_FILE_SIGNATURE_MISMATCH,
                                "Signature mismatch"));

        MockMultipartFile badPdf =
                new MockMultipartFile(
                        "file",
                        "fake.pdf",
                        "application/pdf",
                        "not-a-pdf".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(
                        multipart("/api/v1/files")
                                .file(badPdf)
                                .param("purpose", "KNOWLEDGE_SOURCE")
                                .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("FILE_SIGNATURE_MISMATCH"));
    }

    @Test
    void searchSourcesAndOpenClauseDetailRespectContractShape() throws Exception {
        mockAdmin();

        when(managementService.listSources(any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(
                        new KnowledgeSourceListResponse(
                                1,
                                20,
                                1,
                                List.of(
                                        new KnowledgeSourceVO(
                                                SOURCE_ID,
                                                "FLOOD-EAST-PLAN",
                                                "东校区暴雨防汛应急预案",
                                                "校园安全保卫处",
                                                "校务公开栏",
                                                null,
                                                ADMIN_ID,
                                                NOW,
                                                NOW,
                                                List.of()))));

        mockMvc.perform(
                        get("/api/v1/knowledge/sources")
                                .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].sourceCode").value("FLOOD-EAST-PLAN"));

        CampusRefVO east = new CampusRefVO(EAST_ID, "EAST", "东校区");
        when(searchService.search(any(), any()))
                .thenReturn(
                        new KnowledgeSearchResponse(
                                "积水警戒",
                                NOW,
                                List.of(EAST_ID),
                                1,
                                List.of(
                                        new KnowledgeSearchHitVO(
                                                CHUNK_ID,
                                                CLAUSE_VER_ID,
                                                CLAUSE_ID,
                                                "ART-2",
                                                VERSION_ID,
                                                "2026.1",
                                                SOURCE_ID,
                                                "FLOOD-EAST-PLAN",
                                                "东校区暴雨防汛应急预案",
                                                "校园安全保卫处",
                                                "第2章 > 第2条",
                                                "第2条 积水警戒",
                                                "安排警戒封控与抽排任务。",
                                                0,
                                                12,
                                                0.91,
                                                "SPECIFIC_CAMPUSES",
                                                List.of(east),
                                                NOW,
                                                null,
                                                FILE_ID))));

        mockMvc.perform(
                        post("/api/v1/knowledge/search")
                                .header("Authorization", "Bearer admin-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"query\":\"积水警戒\",\"topK\":5}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].clauseVersionId").value(CLAUSE_VER_ID.toString()))
                .andExpect(jsonPath("$.items[0].locator").value("第2章 > 第2条"));

        when(searchService.getClauseDetail(any(), eq(CLAUSE_VER_ID)))
                .thenReturn(
                        new KnowledgeClauseDetailResponse(
                                CLAUSE_VER_ID,
                                CLAUSE_ID,
                                "ART-2",
                                1L,
                                "第2章 > 第2条",
                                "第2条 积水警戒",
                                "安排警戒封控与抽排任务。",
                                NOW,
                                null,
                                null,
                                new KnowledgeClauseDetailResponse.SourceInfo(
                                        SOURCE_ID,
                                        "FLOOD-EAST-PLAN",
                                        "东校区暴雨防汛应急预案",
                                        "校园安全保卫处",
                                        "校务公开栏"),
                                new KnowledgeClauseDetailResponse.VersionInfo(
                                        VERSION_ID,
                                        "2026.1",
                                        "ACTIVE",
                                        "READY",
                                        "SPECIFIC_CAMPUSES",
                                        List.of(east),
                                        NOW,
                                        null,
                                        null,
                                        FILE_ID,
                                        "flood.md",
                                        "text/markdown"),
                                null,
                                null,
                                List.of(
                                        new KnowledgeClauseDetailResponse.ChunkRef(
                                                CHUNK_ID, 0, 0, 12))));

        mockMvc.perform(
                        get("/api/v1/knowledge/clauses/{id}", CLAUSE_VER_ID)
                                .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.originalText").value("安排警戒封控与抽排任务。"))
                .andExpect(jsonPath("$.version.edition").value("2026.1"));
    }
}
