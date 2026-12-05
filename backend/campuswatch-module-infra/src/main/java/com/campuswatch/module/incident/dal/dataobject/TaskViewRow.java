package com.campuswatch.module.incident.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class TaskViewRow {
    private UUID taskId;
    private UUID incidentId;
    private UUID requirementId;
    private UUID campusId;
    private String campusCode;
    private String campusName;
    private String incidentLocationSummary;
    private String incidentPhase;
    private String incidentRisk;
    private String primaryWarningTitle;
    private Instant incidentAcceptedAt;
    private String title;
    private String requirementDescription;
    private Boolean required;
    private UUID currentAssigneeId;
    private String currentAssigneeLogin;
    private String currentAssigneeName;
    private String status;
    private String acceptanceCriteria;
    private String sourceDraftItemId;
    private UUID dispatchConfirmationId;
    private UUID dispatchedBy;
    private String dispatchedByName;
    private Instant dispatchedAt;
    private Long version;
    private Long assignmentVersion;
    private UUID cancelConfirmationId;
    private UUID replacesTaskId;
    private Instant requirementWaivedAt;
    private String requirementWaiverReason;

    public UUID getTaskId() {
        return taskId;
    }

    public void setTaskId(UUID taskId) {
        this.taskId = taskId;
    }

    public UUID getIncidentId() {
        return incidentId;
    }

    public void setIncidentId(UUID incidentId) {
        this.incidentId = incidentId;
    }

    public UUID getRequirementId() {
        return requirementId;
    }

    public void setRequirementId(UUID requirementId) {
        this.requirementId = requirementId;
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

    public String getIncidentLocationSummary() {
        return incidentLocationSummary;
    }

    public void setIncidentLocationSummary(String incidentLocationSummary) {
        this.incidentLocationSummary = incidentLocationSummary;
    }

    public String getIncidentPhase() {
        return incidentPhase;
    }

    public void setIncidentPhase(String incidentPhase) {
        this.incidentPhase = incidentPhase;
    }

    public String getIncidentRisk() {
        return incidentRisk;
    }

    public void setIncidentRisk(String incidentRisk) {
        this.incidentRisk = incidentRisk;
    }

    public String getPrimaryWarningTitle() {
        return primaryWarningTitle;
    }

    public void setPrimaryWarningTitle(String primaryWarningTitle) {
        this.primaryWarningTitle = primaryWarningTitle;
    }

    public Instant getIncidentAcceptedAt() {
        return incidentAcceptedAt;
    }

    public void setIncidentAcceptedAt(Instant incidentAcceptedAt) {
        this.incidentAcceptedAt = incidentAcceptedAt;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getRequirementDescription() {
        return requirementDescription;
    }

    public void setRequirementDescription(String requirementDescription) {
        this.requirementDescription = requirementDescription;
    }

    public Boolean getRequired() {
        return required;
    }

    public void setRequired(Boolean required) {
        this.required = required;
    }

    public UUID getCurrentAssigneeId() {
        return currentAssigneeId;
    }

    public void setCurrentAssigneeId(UUID currentAssigneeId) {
        this.currentAssigneeId = currentAssigneeId;
    }

    public String getCurrentAssigneeLogin() {
        return currentAssigneeLogin;
    }

    public void setCurrentAssigneeLogin(String currentAssigneeLogin) {
        this.currentAssigneeLogin = currentAssigneeLogin;
    }

    public String getCurrentAssigneeName() {
        return currentAssigneeName;
    }

    public void setCurrentAssigneeName(String currentAssigneeName) {
        this.currentAssigneeName = currentAssigneeName;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getAcceptanceCriteria() {
        return acceptanceCriteria;
    }

    public void setAcceptanceCriteria(String acceptanceCriteria) {
        this.acceptanceCriteria = acceptanceCriteria;
    }

    public String getSourceDraftItemId() {
        return sourceDraftItemId;
    }

    public void setSourceDraftItemId(String sourceDraftItemId) {
        this.sourceDraftItemId = sourceDraftItemId;
    }

    public UUID getDispatchConfirmationId() {
        return dispatchConfirmationId;
    }

    public void setDispatchConfirmationId(UUID dispatchConfirmationId) {
        this.dispatchConfirmationId = dispatchConfirmationId;
    }

    public UUID getDispatchedBy() {
        return dispatchedBy;
    }

    public void setDispatchedBy(UUID dispatchedBy) {
        this.dispatchedBy = dispatchedBy;
    }

    public String getDispatchedByName() {
        return dispatchedByName;
    }

    public void setDispatchedByName(String dispatchedByName) {
        this.dispatchedByName = dispatchedByName;
    }

    public Instant getDispatchedAt() {
        return dispatchedAt;
    }

    public void setDispatchedAt(Instant dispatchedAt) {
        this.dispatchedAt = dispatchedAt;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    public Long getAssignmentVersion() {
        return assignmentVersion;
    }

    public void setAssignmentVersion(Long assignmentVersion) {
        this.assignmentVersion = assignmentVersion;
    }

    public UUID getCancelConfirmationId() {
        return cancelConfirmationId;
    }

    public void setCancelConfirmationId(UUID cancelConfirmationId) {
        this.cancelConfirmationId = cancelConfirmationId;
    }

    public UUID getReplacesTaskId() {
        return replacesTaskId;
    }

    public void setReplacesTaskId(UUID replacesTaskId) {
        this.replacesTaskId = replacesTaskId;
    }

    public Instant getRequirementWaivedAt() {
        return requirementWaivedAt;
    }

    public void setRequirementWaivedAt(Instant requirementWaivedAt) {
        this.requirementWaivedAt = requirementWaivedAt;
    }

    public String getRequirementWaiverReason() {
        return requirementWaiverReason;
    }

    public void setRequirementWaiverReason(String requirementWaiverReason) {
        this.requirementWaiverReason = requirementWaiverReason;
    }
}
