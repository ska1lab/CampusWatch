package com.campuswatch.module.assistance.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class AssistantRunDO {
    private UUID id;
    private UUID actorId;
    private UUID parentRunId;
    private String contextType;
    private UUID contextId;
    private UUID campusId;
    private String mode;
    private String status;
    private String promptText;
    private String supplementFacts;
    private String summaryText;
    private String missingFacts;
    private String verifiedMaterials;
    private String generatedDraftIds;
    private String modelName;
    private String promptVersion;
    private Integer promptTokens;
    private Integer completionTokens;
    private String failureStep;
    private String errorCode;
    private String errorMessage;
    private Instant createdAt;
    private Instant completedAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getActorId() {
        return actorId;
    }

    public void setActorId(UUID actorId) {
        this.actorId = actorId;
    }

    public UUID getParentRunId() {
        return parentRunId;
    }

    public void setParentRunId(UUID parentRunId) {
        this.parentRunId = parentRunId;
    }

    public String getContextType() {
        return contextType;
    }

    public void setContextType(String contextType) {
        this.contextType = contextType;
    }

    public UUID getContextId() {
        return contextId;
    }

    public void setContextId(UUID contextId) {
        this.contextId = contextId;
    }

    public UUID getCampusId() {
        return campusId;
    }

    public void setCampusId(UUID campusId) {
        this.campusId = campusId;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getPromptText() {
        return promptText;
    }

    public void setPromptText(String promptText) {
        this.promptText = promptText;
    }

    public String getSupplementFacts() {
        return supplementFacts;
    }

    public void setSupplementFacts(String supplementFacts) {
        this.supplementFacts = supplementFacts;
    }

    public String getSummaryText() {
        return summaryText;
    }

    public void setSummaryText(String summaryText) {
        this.summaryText = summaryText;
    }

    public String getMissingFacts() {
        return missingFacts;
    }

    public void setMissingFacts(String missingFacts) {
        this.missingFacts = missingFacts;
    }

    public String getVerifiedMaterials() {
        return verifiedMaterials;
    }

    public void setVerifiedMaterials(String verifiedMaterials) {
        this.verifiedMaterials = verifiedMaterials;
    }

    public String getGeneratedDraftIds() {
        return generatedDraftIds;
    }

    public void setGeneratedDraftIds(String generatedDraftIds) {
        this.generatedDraftIds = generatedDraftIds;
    }

    public String getModelName() {
        return modelName;
    }

    public void setModelName(String modelName) {
        this.modelName = modelName;
    }

    public String getPromptVersion() {
        return promptVersion;
    }

    public void setPromptVersion(String promptVersion) {
        this.promptVersion = promptVersion;
    }

    public Integer getPromptTokens() {
        return promptTokens;
    }

    public void setPromptTokens(Integer promptTokens) {
        this.promptTokens = promptTokens;
    }

    public Integer getCompletionTokens() {
        return completionTokens;
    }

    public void setCompletionTokens(Integer completionTokens) {
        this.completionTokens = completionTokens;
    }

    public String getFailureStep() {
        return failureStep;
    }

    public void setFailureStep(String failureStep) {
        this.failureStep = failureStep;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public void setErrorCode(String errorCode) {
        this.errorCode = errorCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(Instant completedAt) {
        this.completedAt = completedAt;
    }
}
