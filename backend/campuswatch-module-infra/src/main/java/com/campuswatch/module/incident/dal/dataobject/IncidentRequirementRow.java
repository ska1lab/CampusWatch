package com.campuswatch.module.incident.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class IncidentRequirementRow {
    private UUID requirementId;
    private UUID incidentId;
    private String description;
    private Boolean required;
    private Instant waivedAt;
    private String waiverReason;
    private UUID waivedBy;
    private String waivedByName;
    private UUID waiverConfirmationId;
    private Instant createdAt;

    public UUID getRequirementId() {
        return requirementId;
    }

    public void setRequirementId(UUID requirementId) {
        this.requirementId = requirementId;
    }

    public UUID getIncidentId() {
        return incidentId;
    }

    public void setIncidentId(UUID incidentId) {
        this.incidentId = incidentId;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Boolean getRequired() {
        return required;
    }

    public void setRequired(Boolean required) {
        this.required = required;
    }

    public Instant getWaivedAt() {
        return waivedAt;
    }

    public void setWaivedAt(Instant waivedAt) {
        this.waivedAt = waivedAt;
    }

    public String getWaiverReason() {
        return waiverReason;
    }

    public void setWaiverReason(String waiverReason) {
        this.waiverReason = waiverReason;
    }

    public UUID getWaivedBy() {
        return waivedBy;
    }

    public void setWaivedBy(UUID waivedBy) {
        this.waivedBy = waivedBy;
    }

    public String getWaivedByName() {
        return waivedByName;
    }

    public void setWaivedByName(String waivedByName) {
        this.waivedByName = waivedByName;
    }

    public UUID getWaiverConfirmationId() {
        return waiverConfirmationId;
    }

    public void setWaiverConfirmationId(UUID waiverConfirmationId) {
        this.waiverConfirmationId = waiverConfirmationId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
