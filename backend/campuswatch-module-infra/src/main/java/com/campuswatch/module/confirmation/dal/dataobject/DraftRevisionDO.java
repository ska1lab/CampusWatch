package com.campuswatch.module.confirmation.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class DraftRevisionDO {
    private UUID draftId;
    private Integer revisionNo;
    private String payload;
    private UUID editorId;
    private String editReason;
    private Instant createdAt;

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

    public String getPayload() {
        return payload;
    }

    public void setPayload(String payload) {
        this.payload = payload;
    }

    public UUID getEditorId() {
        return editorId;
    }

    public void setEditorId(UUID editorId) {
        this.editorId = editorId;
    }

    public String getEditReason() {
        return editReason;
    }

    public void setEditReason(String editReason) {
        this.editReason = editReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
