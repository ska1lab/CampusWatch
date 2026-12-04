package com.campuswatch.module.incident.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class IncidentSummaryRow {

    private UUID incidentId;
    private UUID campusId;
    private String campusCode;
    private String campusName;
    private String locationSummary;
    private String phase;
    private String currentRisk;
    private UUID primaryWarningId;
    private String primaryWarningKind;
    private String primaryWarningTitle;
    private Instant primaryWarningFirstPublishedAt;
    private Instant acceptedAt;
    private UUID acceptedBy;
    private String acceptedByName;
    private UUID intakeReportId;
    private Instant firstReportedAt;
    private UUID predecessorId;
    private String relationKind;
    private Long reportCount;
    private Long riskDecisionCount;
    private Long version;

    public UUID getIncidentId() {
        return incidentId;
    }

    public void setIncidentId(UUID incidentId) {
        this.incidentId = incidentId;
    }

    public UUID getCampusId() {
        return campusId;
    }

    public void setCampusId(UUID campusId) {
        this.campusId = campusId;
    }

    public String getCampusCode() {
        return campusCode;
    }

    public void setCampusCode(String campusCode) {
        this.campusCode = campusCode;
    }

    public String getCampusName() {
        return campusName;
    }

    public void setCampusName(String campusName) {
        this.campusName = campusName;
    }

    public String getLocationSummary() {
        return locationSummary;
    }

    public void setLocationSummary(String locationSummary) {
        this.locationSummary = locationSummary;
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

    public String getPrimaryWarningKind() {
        return primaryWarningKind;
    }

    public void setPrimaryWarningKind(String primaryWarningKind) {
        this.primaryWarningKind = primaryWarningKind;
    }

    public String getPrimaryWarningTitle() {
        return primaryWarningTitle;
    }

    public void setPrimaryWarningTitle(String primaryWarningTitle) {
        this.primaryWarningTitle = primaryWarningTitle;
    }

    public Instant getPrimaryWarningFirstPublishedAt() {
        return primaryWarningFirstPublishedAt;
    }

    public void setPrimaryWarningFirstPublishedAt(Instant primaryWarningFirstPublishedAt) {
        this.primaryWarningFirstPublishedAt = primaryWarningFirstPublishedAt;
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

    public String getAcceptedByName() {
        return acceptedByName;
    }

    public void setAcceptedByName(String acceptedByName) {
        this.acceptedByName = acceptedByName;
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

    public Long getReportCount() {
        return reportCount;
    }

    public void setReportCount(Long reportCount) {
        this.reportCount = reportCount;
    }

    public Long getRiskDecisionCount() {
        return riskDecisionCount;
    }

    public void setRiskDecisionCount(Long riskDecisionCount) {
        this.riskDecisionCount = riskDecisionCount;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }
}
