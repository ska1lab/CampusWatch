package com.campuswatch.module.knowledge.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class QaCitationDO {
    private UUID id;
    private UUID answerId;
    private Integer claimNo;
    private UUID chunkId;
    private UUID clauseVersionId;
    private String quotedRange;
    private Integer startOffset;
    private Integer endOffset;
    private String quotedText;
    private Double relevanceScore;
    private String conflictSide;
    private Instant createdAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getAnswerId() {
        return answerId;
    }

    public void setAnswerId(UUID answerId) {
        this.answerId = answerId;
    }

    public Integer getClaimNo() {
        return claimNo;
    }

    public void setClaimNo(Integer claimNo) {
        this.claimNo = claimNo;
    }

    public UUID getChunkId() {
        return chunkId;
    }

    public void setChunkId(UUID chunkId) {
        this.chunkId = chunkId;
    }

    public UUID getClauseVersionId() {
        return clauseVersionId;
    }

    public void setClauseVersionId(UUID clauseVersionId) {
        this.clauseVersionId = clauseVersionId;
    }

    public String getQuotedRange() {
        return quotedRange;
    }

    public void setQuotedRange(String quotedRange) {
        this.quotedRange = quotedRange;
    }

    public Integer getStartOffset() {
        return startOffset;
    }

    public void setStartOffset(Integer startOffset) {
        this.startOffset = startOffset;
    }

    public Integer getEndOffset() {
        return endOffset;
    }

    public void setEndOffset(Integer endOffset) {
        this.endOffset = endOffset;
    }

    public String getQuotedText() {
        return quotedText;
    }

    public void setQuotedText(String quotedText) {
        this.quotedText = quotedText;
    }

    public Double getRelevanceScore() {
        return relevanceScore;
    }

    public void setRelevanceScore(Double relevanceScore) {
        this.relevanceScore = relevanceScore;
    }

    public String getConflictSide() {
        return conflictSide;
    }

    public void setConflictSide(String conflictSide) {
        this.conflictSide = conflictSide;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
