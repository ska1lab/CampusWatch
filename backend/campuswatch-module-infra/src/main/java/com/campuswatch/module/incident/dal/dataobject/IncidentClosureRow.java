package com.campuswatch.module.incident.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class IncidentClosureRow {
    private UUID incidentId;
    private String mode;
    private String verifiedEvidenceRefs;
    private String conclusion;
    private String noTaskReason;
    private UUID confirmationId;
    private UUID closedBy;
    private String closedByName;
    private Instant closedAt;
    private Instant factCutoff;

    public UUID getIncidentId() {
        return incidentId;
    }

    public void setIncidentId(UUID incidentId) {
        this.incidentId = incidentId;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public String getVerifiedEvidenceRefs() {
        return verifiedEvidenceRefs;
    }

    public void setVerifiedEvidenceRefs(String verifiedEvidenceRefs) {
        this.verifiedEvidenceRefs = verifiedEvidenceRefs;
    }

    public String getConclusion() {
        return conclusion;
    }

    public void setConclusion(String conclusion) {
        this.conclusion = conclusion;
    }

    public String getNoTaskReason() {
        return noTaskReason;
    }

    public void setNoTaskReason(String noTaskReason) {
        this.noTaskReason = noTaskReason;
    }

    public UUID getConfirmationId() {
        return confirmationId;
    }

    public void setConfirmationId(UUID confirmationId) {
        this.confirmationId = confirmationId;
    }

    public UUID getClosedBy() {
        return closedBy;
    }

    public void setClosedBy(UUID closedBy) {
        this.closedBy = closedBy;
    }

    public String getClosedByName() {
        return closedByName;
    }

    public void setClosedByName(String closedByName) {
        this.closedByName = closedByName;
    }

    public Instant getClosedAt() {
        return closedAt;
    }

    public void setClosedAt(Instant closedAt) {
        this.closedAt = closedAt;
    }

    public Instant getFactCutoff() {
        return factCutoff;
    }

    public void setFactCutoff(Instant factCutoff) {
        this.factCutoff = factCutoff;
    }
}
