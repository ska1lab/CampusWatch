package com.campuswatch.module.incident.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class IncidentTaskDO {
    private UUID id;
    private UUID incidentId;
    private UUID requirementId;
    private String title;
    private UUID currentAssigneeId;
    private String status;
    private String acceptanceCriteria;
    private Instant dispatchedAt;
    private UUID dispatchedBy;
    private Long version;
    private Long assignmentVersion;
    private String sourceDraftItemId;
    private UUID dispatchConfirmationId;
    private UUID lastReassignedConfirmationId;
    private UUID cancelConfirmationId;
    private UUID replacesTaskId;
    private Instant updatedAt;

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

    public UUID getRequirementId() {
        return requirementId;
    }

    public void setRequirementId(UUID requirementId) {
        this.requirementId = requirementId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public UUID getCurrentAssigneeId() {
        return currentAssigneeId;
    }

    public void setCurrentAssigneeId(UUID currentAssigneeId) {
        this.currentAssigneeId = currentAssigneeId;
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

    public Instant getDispatchedAt() {
        return dispatchedAt;
    }

    public void setDispatchedAt(Instant dispatchedAt) {
        this.dispatchedAt = dispatchedAt;
    }

    public UUID getDispatchedBy() {
        return dispatchedBy;
    }

    public void setDispatchedBy(UUID dispatchedBy) {
        this.dispatchedBy = dispatchedBy;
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

    public UUID getLastReassignedConfirmationId() {
        return lastReassignedConfirmationId;
    }

    public void setLastReassignedConfirmationId(UUID lastReassignedConfirmationId) {
        this.lastReassignedConfirmationId = lastReassignedConfirmationId;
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

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
