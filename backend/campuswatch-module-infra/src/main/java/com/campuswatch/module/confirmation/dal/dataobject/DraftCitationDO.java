package com.campuswatch.module.confirmation.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class DraftCitationDO {
    private UUID id;
    private UUID draftId;
    private Integer revisionNo;
    private UUID clauseVersionId;
    private UUID clauseId;
    private Long materialRevision;
    private Boolean isCritical;
    private String supportedStatement;
    private String locator;
    private String edition;
    private String sourceTitle;
    private Instant createdAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getDraftId() {
        return draftId;
    }

    public void setDraftId(UUID draftId) {
        this.draftId = draftId;
    }

    public Integer getRevisionNo() {
        return revisionNo;
    }

    public void setRevisionNo(Integer revisionNo) {
        this.revisionNo = revisionNo;
    }

    public UUID getClauseVersionId() {
        return clauseVersionId;
    }

    public void setClauseVersionId(UUID clauseVersionId) {
        this.clauseVersionId = clauseVersionId;
    }

    public UUID getClauseId() {
        return clauseId;
    }

    public void setClauseId(UUID clauseId) {
        this.clauseId = clauseId;
    }

    public Long getMaterialRevision() {
        return materialRevision;
    }

    public void setMaterialRevision(Long materialRevision) {
        this.materialRevision = materialRevision;
    }

    public Boolean getIsCritical() {
        return isCritical;
    }

    public void setIsCritical(Boolean isCritical) {
        this.isCritical = isCritical;
    }

    public String getSupportedStatement() {
        return supportedStatement;
    }

    public void setSupportedStatement(String supportedStatement) {
        this.supportedStatement = supportedStatement;
    }

    public String getLocator() {
        return locator;
    }

    public void setLocator(String locator) {
        this.locator = locator;
    }

    public String getEdition() {
        return edition;
    }

    public void setEdition(String edition) {
        this.edition = edition;
    }

    public String getSourceTitle() {
        return sourceTitle;
    }

    public void setSourceTitle(String sourceTitle) {
        this.sourceTitle = sourceTitle;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
