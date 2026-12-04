package com.campuswatch.module.knowledge.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class KbClauseVersionDO {
    private UUID id;
    private UUID clauseId;
    private UUID versionId;
    private Integer clauseOrder;
    private String locator;
    private String clauseTitle;
    private String originalText;
    private Instant validFrom;
    private Instant validUntil;
    private Instant withdrawnAt;
    private Instant createdAt;
    private String clauseKey;
    private Long materialRevision;
    private Integer chunkCount;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getClauseId() {
        return clauseId;
    }

    public void setClauseId(UUID clauseId) {
        this.clauseId = clauseId;
    }

    public UUID getVersionId() {
        return versionId;
    }

    public void setVersionId(UUID versionId) {
        this.versionId = versionId;
    }

    public Integer getClauseOrder() {
        return clauseOrder;
    }

    public void setClauseOrder(Integer clauseOrder) {
        this.clauseOrder = clauseOrder;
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

    public String getOriginalText() {
        return originalText;
    }

    public void setOriginalText(String originalText) {
        this.originalText = originalText;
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

    public Instant getWithdrawnAt() {
        return withdrawnAt;
    }

    public void setWithdrawnAt(Instant withdrawnAt) {
        this.withdrawnAt = withdrawnAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public String getClauseKey() {
        return clauseKey;
    }

    public void setClauseKey(String clauseKey) {
        this.clauseKey = clauseKey;
    }

    public Long getMaterialRevision() {
        return materialRevision;
    }

    public void setMaterialRevision(Long materialRevision) {
        this.materialRevision = materialRevision;
    }

    public Integer getChunkCount() {
        return chunkCount;
    }

    public void setChunkCount(Integer chunkCount) {
        this.chunkCount = chunkCount;
    }
}
