package com.campuswatch.module.knowledge.service;

import com.campuswatch.module.identity.service.CampusSnapshot;
import com.campuswatch.module.knowledge.controller.vo.QaConflictGroupVO;
import com.campuswatch.module.knowledge.controller.vo.QaMissingFactVO;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Pluggable synthesis port decoupling grounded QA orchestration from concrete LLM providers.
 */
public interface QaSynthesisPort {

    QaSynthesisOutput synthesize(QaSynthesisInput input);

    record RetrievedClauseCandidate(
            UUID chunkId,
            UUID clauseVersionId,
            UUID clauseId,
            String clauseKey,
            UUID versionId,
            String edition,
            UUID sourceId,
            String sourceCode,
            String sourceTitle,
            String publisher,
            String locator,
            String clauseTitle,
            String chunkContent,
            int startOffset,
            int endOffset,
            double score) {}

    record SynthesizedCitation(
            UUID chunkId,
            UUID clauseVersionId,
            int startOffset,
            int endOffset,
            String quotedText,
            String conflictSide) {}

    record SynthesizedClaim(
            int claimNo,
            String statement,
            boolean supported,
            String evidenceStatus,
            List<SynthesizedCitation> citations) {}

    record QaSynthesisInput(
            String question,
            Map<String, String> supplementFacts,
            List<RetrievedClauseCandidate> candidates,
            List<CampusSnapshot> scopeCampuses,
            boolean campusSpecified) {}

    record QaSynthesisOutput(
            QaAnswerStatus status,
            String answerText,
            List<SynthesizedClaim> claims,
            List<QaMissingFactVO> missingFacts,
            String conflictSummary,
            List<QaConflictGroupVO> conflictGroups,
            String modelName,
            String promptVersion,
            int promptTokens,
            int completionTokens) {}
}
