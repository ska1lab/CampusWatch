package com.campuswatch.module.knowledge.service;

import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.file.service.FileAssetService;
import com.campuswatch.module.file.service.FileAssetSnapshot;
import com.campuswatch.module.knowledge.dal.KbClauseMapper;
import com.campuswatch.module.knowledge.dal.KbSourceMapper;
import com.campuswatch.module.knowledge.dal.KbVersionMapper;
import com.campuswatch.module.knowledge.dal.KbVectorStoreMapper;
import com.campuswatch.module.knowledge.dal.dataobject.KbChunkDO;
import com.campuswatch.module.knowledge.dal.dataobject.KbClauseDO;
import com.campuswatch.module.knowledge.dal.dataobject.KbClauseVersionDO;
import com.campuswatch.module.knowledge.dal.dataobject.KbSourceDO;
import com.campuswatch.module.knowledge.dal.dataobject.KbVersionDO;
import com.campuswatch.module.knowledge.service.DeterministicClauseChunker.ClauseChunk;
import com.campuswatch.module.knowledge.service.KnowledgeDocumentParser.ParsedClause;
import com.campuswatch.module.tracking.service.AuditTrailService;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Runs parsing, deterministic chunking, and embedding outside long DB write locks,
 * then commits clauses, deterministic chunks, and pgvector rows atomically.
 * Failures record exact failure_step diagnostics without disturbing existing ACTIVE versions.
 */
@Service
public class KnowledgeIndexingService {

    private final FileAssetService fileAssetService;
    private final KnowledgeDocumentParser documentParser;
    private final DeterministicClauseChunker clauseChunker;
    private final KnowledgeEmbeddingPort embeddingPort;
    private final KbSourceMapper kbSourceMapper;
    private final KbVersionMapper kbVersionMapper;
    private final KbClauseMapper kbClauseMapper;
    private final KbVectorStoreMapper kbVectorStoreMapper;
    private final AuditTrailService auditTrailService;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public KnowledgeIndexingService(
            FileAssetService fileAssetService,
            KnowledgeDocumentParser documentParser,
            DeterministicClauseChunker clauseChunker,
            KnowledgeEmbeddingPort embeddingPort,
            KbSourceMapper kbSourceMapper,
            KbVersionMapper kbVersionMapper,
            KbClauseMapper kbClauseMapper,
            KbVectorStoreMapper kbVectorStoreMapper,
            AuditTrailService auditTrailService,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.fileAssetService = fileAssetService;
        this.documentParser = documentParser;
        this.clauseChunker = clauseChunker;
        this.embeddingPort = embeddingPort;
        this.kbSourceMapper = kbSourceMapper;
        this.kbVersionMapper = kbVersionMapper;
        this.kbClauseMapper = kbClauseMapper;
        this.kbVectorStoreMapper = kbVectorStoreMapper;
        this.auditTrailService = auditTrailService;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    private record PreparedChunk(
            ParsedClause clause,
            UUID clauseVersionId,
            ClauseChunk chunk,
            float[] embedding) {}

    public void executeIndexing(
            KbSourceDO source,
            KbVersionDO version,
            List<UUID> campusIds,
            AuthenticatedActor actor,
            String traceId) {
        KnowledgeFailureStep currentStep = KnowledgeFailureStep.FETCH_FILE;
        try {
            FileAssetSnapshot fileSnapshot =
                    fileAssetService
                            .findSnapshot(version.getFileId())
                            .orElseThrow(
                                    () ->
                                            new KnowledgePipelineException(
                                                    KnowledgeFailureStep.FETCH_FILE,
                                                    "未找到关联的文件元数据: " + version.getFileId()));
            byte[] fileBytes = fileAssetService.loadContentBytes(version.getFileId());

            currentStep = KnowledgeFailureStep.PARSE_DOCUMENT;
            List<ParsedClause> parsedClauses =
                    documentParser.parse(fileSnapshot.mediaType(), fileBytes);

            currentStep = KnowledgeFailureStep.CHUNK_CLAUSES;
            List<PreparedChunk> pendingChunks = new ArrayList<>();
            List<String> textsToEmbed = new ArrayList<>();
            for (ParsedClause clause : parsedClauses) {
                UUID clauseVersionId =
                        DeterministicClauseChunker.deterministicClauseVersionId(
                                version.getId(), clause.clauseKey());
                List<ClauseChunk> chunks =
                        clauseChunker.chunk(
                                version.getId(), clause.clauseKey(), clause.originalText());
                for (ClauseChunk chunk : chunks) {
                    pendingChunks.add(new PreparedChunk(clause, clauseVersionId, chunk, null));
                    textsToEmbed.add(clause.locator() + "\n" + chunk.content());
                }
            }
            if (pendingChunks.isEmpty()) {
                throw new KnowledgePipelineException(
                        KnowledgeFailureStep.CHUNK_CLAUSES, "条款切片后未生成任何有效分块");
            }

            currentStep = KnowledgeFailureStep.EMBED_CHUNKS;
            List<float[]> vectors = embeddingPort.embedAll(textsToEmbed);
            if (vectors == null || vectors.size() != pendingChunks.size()) {
                throw new KnowledgePipelineException(
                        KnowledgeFailureStep.EMBED_CHUNKS, "嵌入向量数量与分块数量不一致");
            }
            int expectedDimensions = embeddingPort.dimensions();
            List<PreparedChunk> embeddedChunks = new ArrayList<>(pendingChunks.size());
            for (int i = 0; i < pendingChunks.size(); i++) {
                float[] vec = vectors.get(i);
                if (vec == null || vec.length != expectedDimensions) {
                    throw new KnowledgePipelineException(
                            KnowledgeFailureStep.EMBED_CHUNKS,
                            "嵌入向量维度不匹配，期望 "
                                    + expectedDimensions
                                    + "，实际 "
                                    + (vec == null ? 0 : vec.length));
                }
                PreparedChunk item = pendingChunks.get(i);
                embeddedChunks.add(
                        new PreparedChunk(
                                item.clause(), item.clauseVersionId(), item.chunk(), vec));
            }

            currentStep = KnowledgeFailureStep.WRITE_VECTOR_STORE;
            commitIndexedArtifacts(source, version, campusIds, parsedClauses, embeddedChunks);
        } catch (Exception ex) {
            KnowledgeFailureStep failedStep =
                    (ex instanceof KnowledgePipelineException pipelineEx)
                            ? pipelineEx.getStep()
                            : currentStep;
            String message = sanitizeFailureMessage(ex.getMessage(), failedStep);
            recordFailure(version, campusIds, actor, traceId, failedStep, message);
        }
    }

    private void commitIndexedArtifacts(
            KbSourceDO source,
            KbVersionDO version,
            List<UUID> campusIds,
            List<ParsedClause> parsedClauses,
            List<PreparedChunk> embeddedChunks) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        List<String> campusIdStrings = campusIds.stream().map(UUID::toString).toList();

        transactionTemplate.executeWithoutResult(
                status -> {
                    List<UUID> previousChunkIds =
                            kbClauseMapper.selectChunkIdsByVersionId(version.getId());
                    Set<UUID> activeChunkIds = new HashSet<>();
                    Map<String, UUID> clauseIdByKey = new LinkedHashMap<>();

                    for (ParsedClause clause : parsedClauses) {
                        KbClauseDO clauseDO = new KbClauseDO();
                        clauseDO.setId(UUID.randomUUID());
                        clauseDO.setSourceId(source.getId());
                        clauseDO.setClauseKey(clause.clauseKey());
                        clauseDO.setMaterialRevision(1L);
                        clauseDO.setCreatedAt(now);
                        clauseDO.setUpdatedAt(now);
                        kbClauseMapper.insertClauseIgnoreConflict(clauseDO);

                        KbClauseDO persistedClause =
                                kbClauseMapper.selectClauseBySourceAndKey(
                                        source.getId(), clause.clauseKey());
                        clauseIdByKey.put(clause.clauseKey(), persistedClause.getId());

                        UUID clauseVersionId =
                                DeterministicClauseChunker.deterministicClauseVersionId(
                                        version.getId(), clause.clauseKey());
                        KbClauseVersionDO cv = new KbClauseVersionDO();
                        cv.setId(clauseVersionId);
                        cv.setClauseId(persistedClause.getId());
                        cv.setVersionId(version.getId());
                        cv.setClauseOrder(clause.order());
                        cv.setLocator(clause.locator());
                        cv.setClauseTitle(clause.clauseTitle());
                        cv.setOriginalText(clause.originalText());
                        cv.setValidFrom(version.getValidFrom());
                        cv.setValidUntil(version.getValidUntil());
                        cv.setWithdrawnAt(null);
                        cv.setCreatedAt(now);
                        kbClauseMapper.upsertClauseVersion(cv);
                    }

                    for (PreparedChunk prepared : embeddedChunks) {
                        ClauseChunk chunk = prepared.chunk();
                        activeChunkIds.add(chunk.chunkId());

                        KbChunkDO chunkDO = new KbChunkDO();
                        chunkDO.setId(chunk.chunkId());
                        chunkDO.setClauseVersionId(prepared.clauseVersionId());
                        chunkDO.setOrdinal(chunk.ordinal());
                        chunkDO.setStartOffset(chunk.startOffset());
                        chunkDO.setEndOffset(chunk.endOffset());
                        chunkDO.setContent(chunk.content());
                        chunkDO.setCreatedAt(now);
                        kbClauseMapper.upsertChunk(chunkDO);

                        Map<String, Object> metadata = new LinkedHashMap<>();
                        metadata.put("chunkId", chunk.chunkId().toString());
                        metadata.put("clauseVersionId", prepared.clauseVersionId().toString());
                        metadata.put(
                                "clauseId",
                                clauseIdByKey.get(prepared.clause().clauseKey()).toString());
                        metadata.put("clauseKey", prepared.clause().clauseKey());
                        metadata.put("versionId", version.getId().toString());
                        metadata.put("sourceId", source.getId().toString());
                        metadata.put("sourceCode", source.getSourceCode());
                        metadata.put("edition", version.getEdition());
                        metadata.put("locator", prepared.clause().locator());
                        metadata.put("scopeType", version.getScopeType());
                        metadata.put("campusIds", campusIdStrings);

                        String metadataJson = objectMapper.writeValueAsString(metadata);
                        String vectorLiteral = VectorLiteralFormatter.format(prepared.embedding());
                        kbVectorStoreMapper.upsertVector(
                                chunk.chunkId(), chunk.content(), metadataJson, vectorLiteral);
                    }

                    for (UUID oldChunkId : previousChunkIds) {
                        if (!activeChunkIds.contains(oldChunkId)) {
                            kbVectorStoreMapper.deleteById(oldChunkId);
                            kbClauseMapper.deleteChunkById(oldChunkId);
                        }
                    }

                    kbVersionMapper.updateIndexState(
                            version.getId(), KnowledgeIndexStatus.READY.name(), null, null, now);
                    kbSourceMapper.touchUpdatedAt(source.getId(), now);
                });
    }

    private void recordFailure(
            KbVersionDO version,
            List<UUID> campusIds,
            AuthenticatedActor actor,
            String traceId,
            KnowledgeFailureStep step,
            String message) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        transactionTemplate.executeWithoutResult(
                status ->
                        kbVersionMapper.updateIndexState(
                                version.getId(),
                                KnowledgeIndexStatus.FAILED.name(),
                                step.name(),
                                message,
                                now));
        UUID campusRef = (campusIds != null && !campusIds.isEmpty()) ? campusIds.get(0) : null;
        auditTrailService.recordAttempt(
                traceId,
                actor.accountId(),
                campusRef,
                "INDEX_KNOWLEDGE_VERSION",
                version.getId(),
                null,
                "FAILED",
                step.name());
    }

    private static String sanitizeFailureMessage(String raw, KnowledgeFailureStep step) {
        if (raw == null || raw.isBlank()) {
            return "索引步骤失败: " + step.name();
        }
        String trimmed = raw.trim();
        return trimmed.length() > 500 ? trimmed.substring(0, 500) : trimmed;
    }
}
