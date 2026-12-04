package com.campuswatch.module.knowledge.service;

import com.campuswatch.module.knowledge.config.KnowledgeProperties;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Splits parsed clauses into deterministic, offset-accurate chunks with reproducible chunk UUIDs
 * so re-indexing the same version never creates duplicate active chunks or vector rows.
 */
@Component
public class DeterministicClauseChunker {

    private final int maxChunkChars;
    private final int overlapChars;

    @Autowired
    public DeterministicClauseChunker(KnowledgeProperties properties) {
        this(properties.getMaxChunkChars(), properties.getChunkOverlapChars());
    }

    public DeterministicClauseChunker(int maxChunkChars, int overlapChars) {
        if (maxChunkChars <= 0) {
            throw new IllegalArgumentException("maxChunkChars must be positive");
        }
        if (overlapChars < 0 || overlapChars >= maxChunkChars) {
            throw new IllegalArgumentException("overlapChars must be in [0, maxChunkChars)");
        }
        this.maxChunkChars = maxChunkChars;
        this.overlapChars = overlapChars;
    }

    public record ClauseChunk(
            UUID chunkId, int ordinal, int startOffset, int endOffset, String content) {}

    public List<ClauseChunk> chunk(UUID versionId, String clauseKey, String originalText) {
        if (originalText == null || originalText.isBlank()) {
            throw new KnowledgePipelineException(
                    KnowledgeFailureStep.CHUNK_CLAUSES, "条款原文为空，无法生成分块: " + clauseKey);
        }
        int length = originalText.length();
        List<ClauseChunk> chunks = new ArrayList<>();
        if (length <= maxChunkChars) {
            chunks.add(
                    new ClauseChunk(
                            deterministicChunkId(versionId, clauseKey, 0),
                            0,
                            0,
                            length,
                            originalText));
            return chunks;
        }

        int start = 0;
        int ordinal = 0;
        while (start < length) {
            int end = Math.min(start + maxChunkChars, length);
            String slice = originalText.substring(start, end);
            chunks.add(
                    new ClauseChunk(
                            deterministicChunkId(versionId, clauseKey, ordinal),
                            ordinal,
                            start,
                            end,
                            slice));
            if (end >= length) {
                break;
            }
            start = Math.max(start + 1, end - overlapChars);
            ordinal++;
        }
        return chunks;
    }

    public static UUID deterministicChunkId(UUID versionId, String clauseKey, int ordinal) {
        String key = "kb_chunk:" + versionId + ":" + clauseKey + ":" + ordinal;
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }

    public static UUID deterministicClauseVersionId(UUID versionId, String clauseKey) {
        String key = "kb_clause_version:" + versionId + ":" + clauseKey;
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }
}
