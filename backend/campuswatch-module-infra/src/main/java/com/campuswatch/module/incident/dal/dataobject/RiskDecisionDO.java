package com.campuswatch.module.incident.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class RiskDecisionDO {

    private UUID id;
    private UUID incidentId;
    private String previousRisk;
    private String newRisk;
    private String facts;
    private String basisRefs;
    private String reason;
    private UUID confirmationId;
    private UUID decidedBy;
    private Instant decidedAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getIncidentId() {
        return incidentId;
    }

    public void setIncidentId(UUID incidentId) {
        this.incidentId = incidentId;
    }

    public String getPreviousRisk() {
        return previousRisk;
    }

    public void setPreviousRisk(String previousRisk) {
        this.previousRisk = previousRisk;
    }

    public String getNewRisk() {
        return newRisk;
    }

    public void setNewRisk(String newRisk) {
        this.newRisk = newRisk;
    }

    public String getFacts() {
        return facts;
    }

    public void setFacts(String facts) {
        this.facts = facts;
    }

    public String getBasisRefs() {
        return basisRefs;
    }

    public void setBasisRefs(String basisRefs) {
        this.basisRefs = basisRefs;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public UUID getConfirmationId() {
        return confirmationId;
    }

    public void setConfirmationId(UUID confirmationId) {
        this.confirmationId = confirmationId;
    }

    public UUID getDecidedBy() {
        return decidedBy;
    }

    public void setDecidedBy(UUID decidedBy) {
        this.decidedBy = decidedBy;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }

    public void setDecidedAt(Instant decidedAt) {
        this.decidedAt = decidedAt;
    }
}
