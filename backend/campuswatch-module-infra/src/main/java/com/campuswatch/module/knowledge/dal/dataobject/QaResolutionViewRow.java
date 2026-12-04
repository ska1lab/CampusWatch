package com.campuswatch.module.knowledge.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class QaResolutionViewRow {
    private UUID id;
    private UUID answerId;
    private UUID adminId;
    private String adminDisplayName;
    private String reason;
    private String citedClauseVersionIds;
    private Instant decidedAt;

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

    public UUID getAdminId() {
        return adminId;
    }

    public void setAdminId(UUID adminId) {
        this.adminId = adminId;
    }

    public String getAdminDisplayName() {
        return adminDisplayName;
    }

    public void setAdminDisplayName(String adminDisplayName) {
        this.adminDisplayName = adminDisplayName;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public String getCitedClauseVersionIds() {
        return citedClauseVersionIds;
    }

    public void setCitedClauseVersionIds(String citedClauseVersionIds) {
        this.citedClauseVersionIds = citedClauseVersionIds;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }

    public void setDecidedAt(Instant decidedAt) {
        this.decidedAt = decidedAt;
    }
}
