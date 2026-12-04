package com.campuswatch.module.knowledge.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class KbSearchHitRow {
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
    private String chunkContent;
    private Integer startOffset;
    private Integer endOffset;
    private Double score;
    private String scopeType;
    private Instant validFrom;
    private Instant validUntil;
    private UUID fileId;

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

    public String getChunkContent() {
        return chunkContent;
    }

    public void setChunkContent(String chunkContent) {
        this.chunkContent = chunkContent;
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

    public Double getScore() {
        return score;
    }

    public void setScore(Double score) {
        this.score = score;
    }

    public String getScopeType() {
        return scopeType;
    }

    public void setScopeType(String scopeType) {
        this.scopeType = scopeType;
    }

    public Instant getValidFrom() {
        return validFrom;
    }

    public void setValidFrom(Instant validFrom) {
        this.validFrom = validFrom;
    }

    public Instant getValidUntil() {
        return validUntil;
    }

    public void setValidUntil(Instant validUntil) {
        this.validUntil = validUntil;
    }

    public UUID getFileId() {
        return fileId;
    }

    public void setFileId(UUID fileId) {
        this.fileId = fileId;
    }
}
