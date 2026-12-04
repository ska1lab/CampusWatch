package com.campuswatch.module.knowledge.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class QaAnswerDO {
    private UUID id;
    private UUID askerId;
    private UUID parentAnswerId;
    private String contextType;
    private UUID contextId;
    private UUID campusId;
    private String effectiveCampusIds;
    private String question;
    private String supplementFacts;
    private Instant retrievedAt;
    private String status;
    private String answerText;
    private String claims;
    private String missingFacts;
    private String conflictSummary;
    private String conflictGroups;
    private String modelName;
    private String promptVersion;
    private Integer promptTokens;
    private Integer completionTokens;
    private String errorCode;
    private String errorMessage;
    private Instant createdAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getAskerId() {
        return askerId;
    }

    public void setAskerId(UUID askerId) {
        this.askerId = askerId;
    }

    public UUID getParentAnswerId() {
        return parentAnswerId;
    }

    public void setParentAnswerId(UUID parentAnswerId) {
        this.parentAnswerId = parentAnswerId;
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

    public String getEffectiveCampusIds() {
        return effectiveCampusIds;
    }

    public void setEffectiveCampusIds(String effectiveCampusIds) {
        this.effectiveCampusIds = effectiveCampusIds;
    }

    public String getQuestion() {
        return question;
    }

    public void setQuestion(String question) {
        this.question = question;
    }

    public String getSupplementFacts() {
        return supplementFacts;
    }

    public void setSupplementFacts(String supplementFacts) {
        this.supplementFacts = supplementFacts;
    }

    public Instant getRetrievedAt() {
        return retrievedAt;
    }

    public void setRetrievedAt(Instant retrievedAt) {
        this.retrievedAt = retrievedAt;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getAnswerText() {
        return answerText;
    }

    public void setAnswerText(String answerText) {
        this.answerText = answerText;
    }

    public String getClaims() {
        return claims;
    }

    public void setClaims(String claims) {
        this.claims = claims;
    }

    public String getMissingFacts() {
        return missingFacts;
    }

    public void setMissingFacts(String missingFacts) {
        this.missingFacts = missingFacts;
    }

    public String getConflictSummary() {
        return conflictSummary;
    }

    public void setConflictSummary(String conflictSummary) {
        this.conflictSummary = conflictSummary;
    }

    public String getConflictGroups() {
        return conflictGroups;
    }

    public void setConflictGroups(String conflictGroups) {
        this.conflictGroups = conflictGroups;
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
}
