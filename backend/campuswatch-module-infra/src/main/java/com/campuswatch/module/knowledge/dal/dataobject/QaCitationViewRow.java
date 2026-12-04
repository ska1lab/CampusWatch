package com.campuswatch.module.knowledge.dal.dataobject;

import java.util.UUID;

public class QaCitationViewRow {
    private UUID citationId;
    private Integer claimNo;
    private UUID chunkId;
    private UUID clauseVersionId;
    private UUID clauseId;
    private String clauseKey;
    private UUID versionId;
    private String edition;
    private UUID sourceId;
    private String sourceCode;
    private String sourceTitle;
    private String publisher;
    private String locator;
    private String clauseTitle;
    private String quotedRange;
    private Integer startOffset;
    private Integer endOffset;
    private String quotedText;
    private Double relevanceScore;
    private String conflictSide;

    public UUID getCitationId() {
        return citationId;
    }

    public void setCitationId(UUID citationId) {
        this.citationId = citationId;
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

    public UUID getClauseId() {
        return clauseId;
    }

    public void setClauseId(UUID clauseId) {
        this.clauseId = clauseId;
    }

    public String getClauseKey() {
        return clauseKey;
    }

    public void setClauseKey(String clauseKey) {
        this.clauseKey = clauseKey;
    }

    public UUID getVersionId() {
        return versionId;
    }

    public void setVersionId(UUID versionId) {
        this.versionId = versionId;
    }

    public String getEdition() {
        return edition;
    }

    public void setEdition(String edition) {
        this.edition = edition;
    }

    public UUID getSourceId() {
        return sourceId;
    }

    public void setSourceId(UUID sourceId) {
        this.sourceId = sourceId;
    }

    public String getSourceCode() {
        return sourceCode;
    }

    public void setSourceCode(String sourceCode) {
        this.sourceCode = sourceCode;
    }

    public String getSourceTitle() {
        return sourceTitle;
    }

    public void setSourceTitle(String sourceTitle) {
        this.sourceTitle = sourceTitle;
    }

    public String getPublisher() {
        return publisher;
    }

    public void setPublisher(String publisher) {
        this.publisher = publisher;
    }

    public String getLocator() {
        return locator;
    }

    public void setLocator(String locator) {
        this.locator = locator;
    }

    public String getClauseTitle() {
        return clauseTitle;
    }

    public void setClauseTitle(String clauseTitle) {
        this.clauseTitle = clauseTitle;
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
}
