package com.campuswatch.module.incident.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class IncidentDO {

    private UUID id;
    private UUID campusId;
    private String phase;
    private String currentRisk;
    private UUID primaryWarningId;
    private Instant acceptedAt;
    private UUID acceptedBy;
    private UUID intakeReportId;
    private Instant firstReportedAt;
    private UUID predecessorId;
    private String relationKind;
    private Long version;
    private Instant updatedAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getCampusId() {
        return campusId;
    }

    public void setCampusId(UUID campusId) {
        this.campusId = campusId;
    }

    public String getPhase() {
        return phase;
    }

    public void setPhase(String phase) {
        this.phase = phase;
    }

    public String getCurrentRisk() {
        return currentRisk;
    }

    public void setCurrentRisk(String currentRisk) {
        this.currentRisk = currentRisk;
    }

    public UUID getPrimaryWarningId() {
        return primaryWarningId;
    }

    public void setPrimaryWarningId(UUID primaryWarningId) {
        this.primaryWarningId = primaryWarningId;
    }

    public Instant getAcceptedAt() {
        return acceptedAt;
    }

    public void setAcceptedAt(Instant acceptedAt) {
        this.acceptedAt = acceptedAt;
    }

    public UUID getAcceptedBy() {
        return acceptedBy;
    }

    public void setAcceptedBy(UUID acceptedBy) {
        this.acceptedBy = acceptedBy;
    }

    public UUID getIntakeReportId() {
        return intakeReportId;
    }

    public void setIntakeReportId(UUID intakeReportId) {
        this.intakeReportId = intakeReportId;
    }

    public Instant getFirstReportedAt() {
        return firstReportedAt;
    }

    public void setFirstReportedAt(Instant firstReportedAt) {
        this.firstReportedAt = firstReportedAt;
    }

    public UUID getPredecessorId() {
        return predecessorId;
    }

    public void setPredecessorId(UUID predecessorId) {
        this.predecessorId = predecessorId;
    }

    public String getRelationKind() {
        return relationKind;
    }

    public void setRelationKind(String relationKind) {
        this.relationKind = relationKind;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
