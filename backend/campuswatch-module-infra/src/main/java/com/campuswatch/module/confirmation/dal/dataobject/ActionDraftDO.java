package com.campuswatch.module.confirmation.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class ActionDraftDO {
    private UUID id;
    private UUID authorId;
    private UUID sourceRunId;
    private String origin;
    private String actionType;
    private UUID targetRef;
    private String status;
    private Integer currentRevisionNo;
    private Long version;
    private Instant createdAt;
    private Instant updatedAt;
    private UUID dismissedBy;
    private Instant dismissedAt;
    private String dismissReason;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getAuthorId() {
        return authorId;
    }

    public void setAuthorId(UUID authorId) {
        this.authorId = authorId;
    }

    public UUID getSourceRunId() {
        return sourceRunId;
    }

    public void setSourceRunId(UUID sourceRunId) {
        this.sourceRunId = sourceRunId;
    }

    public String getOrigin() {
        return origin;
    }

    public void setOrigin(String origin) {
        this.origin = origin;
    }

    public String getActionType() {
        return actionType;
    }

    public void setActionType(String actionType) {
        this.actionType = actionType;
    }

    public UUID getTargetRef() {
        return targetRef;
    }

    public void setTargetRef(UUID targetRef) {
        this.targetRef = targetRef;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Integer getCurrentRevisionNo() {
        return currentRevisionNo;
    }

    public void setCurrentRevisionNo(Integer currentRevisionNo) {
        this.currentRevisionNo = currentRevisionNo;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public UUID getDismissedBy() {
        return dismissedBy;
    }

    public void setDismissedBy(UUID dismissedBy) {
        this.dismissedBy = dismissedBy;
    }

    public Instant getDismissedAt() {
        return dismissedAt;
    }

    public void setDismissedAt(Instant dismissedAt) {
        this.dismissedAt = dismissedAt;
    }

    public String getDismissReason() {
        return dismissReason;
    }

    public void setDismissReason(String dismissReason) {
        this.dismissReason = dismissReason;
    }
}
