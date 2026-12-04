package com.campuswatch.module.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.file.service.FileAssetService;
import com.campuswatch.module.file.service.FileAssetSnapshot;
import com.campuswatch.module.file.service.FilePurpose;
import com.campuswatch.module.knowledge.dal.KbClauseMapper;
import com.campuswatch.module.knowledge.dal.KbSourceMapper;
import com.campuswatch.module.knowledge.dal.KbVectorStoreMapper;
import com.campuswatch.module.knowledge.dal.KbVersionMapper;
import com.campuswatch.module.knowledge.dal.dataobject.KbClauseDO;
import com.campuswatch.module.knowledge.dal.dataobject.KbSourceDO;
import com.campuswatch.module.knowledge.dal.dataobject.KbVersionDO;
import com.campuswatch.module.knowledge.service.DeterministicClauseChunker;
import com.campuswatch.module.knowledge.service.KnowledgeDocumentParser;
import com.campuswatch.module.knowledge.service.KnowledgeEmbeddingPort;
import com.campuswatch.module.knowledge.service.KnowledgeFailureStep;
import com.campuswatch.module.knowledge.service.KnowledgeIndexStatus;
import com.campuswatch.module.knowledge.service.KnowledgeIndexingService;
import com.campuswatch.module.tracking.service.AuditTrailService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import tools.jackson.databind.ObjectMapper;

class KnowledgeIndexingServiceTest {

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final UUID ADMIN_ID = UUID.fromString("22222222-2222-4222-8222-000000000002");
    private static final UUID FILE_ID = UUID.fromString("33333333-3333-4333-8333-000000000001");
    private static final UUID SOURCE_ID = UUID.fromString("44444444-4444-4444-8444-000000000001");
    private static final UUID VERSION_ID = UUID.fromString("55555555-5555-4555-8555-000000000001");
    private static final Instant NOW = Instant.parse("2026-12-05T08:00:00Z");

    private FileAssetService fileAssetService;
    private KnowledgeEmbeddingPort embeddingPort;
    private KbSourceMapper kbSourceMapper;
    private KbVersionMapper kbVersionMapper;
    private KbClauseMapper kbClauseMapper;
    private KbVectorStoreMapper kbVectorStoreMapper;
    private AuditTrailService auditTrailService;
    private KnowledgeIndexingService indexingService;

    @BeforeEach
    void setUp() {
        fileAssetService = mock(FileAssetService.class);
        embeddingPort = mock(KnowledgeEmbeddingPort.class);
        kbSourceMapper = mock(KbSourceMapper.class);
        kbVersionMapper = mock(KbVersionMapper.class);
        kbClauseMapper = mock(KbClauseMapper.class);
        kbVectorStoreMapper = mock(KbVectorStoreMapper.class);
        auditTrailService = mock(AuditTrailService.class);

        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        TransactionStatus txStatus = new SimpleTransactionStatus();
        when(txManager.getTransaction(any())).thenReturn(txStatus);

        indexingService =
                new KnowledgeIndexingService(
                        fileAssetService,
                        new KnowledgeDocumentParser(),
                        new DeterministicClauseChunker(500, 60),
                        embeddingPort,
                        kbSourceMapper,
                        kbVersionMapper,
                        kbClauseMapper,
                        kbVectorStoreMapper,
                        auditTrailService,
                        new ObjectMapper(),
                        txManager,
                        Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void recordsEmbedChunksFailureStepAndRetriesWithoutDuplicatingChunkIds() {
        AuthenticatedActor admin =
                new AuthenticatedActor(
                        ADMIN_ID,
                        "admin.east",
                        "李华",
                        ActorRole.DUTY_ADMIN,
                        EAST_ID,
                        Set.of(EAST_ID),
                        UUID.randomUUID(),
                        NOW.plusSeconds(3600));

        KbSourceDO source = new KbSourceDO();
        source.setId(SOURCE_ID);
        source.setSourceCode("FLOOD-EAST-PLAN");
        source.setTitle("东校区暴雨防汛应急预案");

        KbVersionDO version = new KbVersionDO();
        version.setId(VERSION_ID);
        version.setSourceId(SOURCE_ID);
        version.setEdition("2026.2");
        version.setFileId(FILE_ID);
        version.setScopeType("SPECIFIC_CAMPUSES");
        version.setValidFrom(NOW);

        String content = "# 第1章 处置\n## 第1条 东门积水警戒\n安排警戒线与抽排任务。\n";
        when(fileAssetService.findSnapshot(FILE_ID))
                .thenReturn(
                        Optional.of(
                                new FileAssetSnapshot(
                                        FILE_ID,
                                        ADMIN_ID,
                                        FilePurpose.KNOWLEDGE_SOURCE,
                                        "plan.md",
                                        "text/markdown",
                                        content.length(),
                                        "a".repeat(64),
                                        "PASSED",
                                        NOW)));
        when(fileAssetService.loadContentBytes(FILE_ID))
                .thenReturn(content.getBytes(StandardCharsets.UTF_8));
        when(embeddingPort.dimensions()).thenReturn(4);

        // Attempt 1: simulate embedding timeout failure
        when(embeddingPort.embedAll(anyList()))
                .thenThrow(new RuntimeException("Embedding upstream timeout"));

        indexingService.executeIndexing(source, version, List.of(EAST_ID), admin, "trace-fail-1");

        verify(kbVersionMapper)
                .updateIndexState(
                        eq(VERSION_ID),
                        eq(KnowledgeIndexStatus.FAILED.name()),
                        eq(KnowledgeFailureStep.EMBED_CHUNKS.name()),
                        eq("Embedding upstream timeout"),
                        eq(NOW));
        verify(auditTrailService)
                .recordAttempt(
                        eq("trace-fail-1"),
                        eq(ADMIN_ID),
                        eq(EAST_ID),
                        eq("INDEX_KNOWLEDGE_VERSION"),
                        eq(VERSION_ID),
                        isNull(),
                        eq("FAILED"),
                        eq(KnowledgeFailureStep.EMBED_CHUNKS.name()));
        verify(kbVectorStoreMapper, never()).upsertVector(any(), any(), any(), any());

        // Attempt 2 & 3: retry succeeds twice with identical deterministic chunk UUID
        KbClauseDO persistedClause = new KbClauseDO();
        persistedClause.setId(UUID.randomUUID());
        persistedClause.setSourceId(SOURCE_ID);
        persistedClause.setClauseKey("ART-1");
        when(kbClauseMapper.selectClauseBySourceAndKey(SOURCE_ID, "ART-1"))
                .thenReturn(persistedClause);
        when(kbClauseMapper.selectChunkIdsByVersionId(VERSION_ID)).thenReturn(List.of());
        doReturn(List.of(new float[] {0.5f, 0.5f, 0.5f, 0.5f}))
                .when(embeddingPort)
                .embedAll(anyList());

        indexingService.executeIndexing(source, version, List.of(EAST_ID), admin, "trace-ok-2");
        indexingService.executeIndexing(source, version, List.of(EAST_ID), admin, "trace-ok-3");

        ArgumentCaptor<UUID> chunkIdCaptor = ArgumentCaptor.forClass(UUID.class);
        verify(kbVectorStoreMapper, times(2))
                .upsertVector(chunkIdCaptor.capture(), anyString(), anyString(), anyString());
        assertThat(chunkIdCaptor.getAllValues().get(0))
                .isEqualTo(chunkIdCaptor.getAllValues().get(1));
        assertThat(chunkIdCaptor.getAllValues().get(0))
                .isEqualTo(DeterministicClauseChunker.deterministicChunkId(VERSION_ID, "ART-1", 0));
    }
}
