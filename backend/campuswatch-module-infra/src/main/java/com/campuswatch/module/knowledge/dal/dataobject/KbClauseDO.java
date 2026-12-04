package com.campuswatch.module.knowledge.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class KbClauseDO {
    private UUID id;
    private UUID sourceId;
    private String clauseKey;
    private Long materialRevision;
    private Instant createdAt;
    private Instant updatedAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getSourceId() {
        return sourceId;
    }

    public void setSourceId(UUID sourceId) {
        this.sourceId = sourceId;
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

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
