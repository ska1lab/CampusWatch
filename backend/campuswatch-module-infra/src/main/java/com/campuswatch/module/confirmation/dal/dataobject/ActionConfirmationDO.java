package com.campuswatch.module.confirmation.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class ActionConfirmationDO {
    private UUID id;
    private UUID actorId;
    private String actionType;
    private UUID targetRef;
    private Long expectedTargetVersion;
    private UUID draftId;
    private Integer revisionNo;
    private String selectedItemIds;
    private String reviewedDigest;
    private String audienceDigest;
    private String reviewedSnapshot;
    private Instant confirmedAt;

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

    public Long getExpectedTargetVersion() {
        return expectedTargetVersion;
    }

    public void setExpectedTargetVersion(Long expectedTargetVersion) {
        this.expectedTargetVersion = expectedTargetVersion;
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

    public String getSelectedItemIds() {
        return selectedItemIds;
    }

    public void setSelectedItemIds(String selectedItemIds) {
        this.selectedItemIds = selectedItemIds;
    }

    public String getReviewedDigest() {
        return reviewedDigest;
    }

    public void setReviewedDigest(String reviewedDigest) {
        this.reviewedDigest = reviewedDigest;
    }

    public String getAudienceDigest() {
        return audienceDigest;
    }

    public void setAudienceDigest(String audienceDigest) {
        this.audienceDigest = audienceDigest;
    }

    public String getReviewedSnapshot() {
        return reviewedSnapshot;
    }

    public void setReviewedSnapshot(String reviewedSnapshot) {
        this.reviewedSnapshot = reviewedSnapshot;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public void setConfirmedAt(Instant confirmedAt) {
        this.confirmedAt = confirmedAt;
    }
}
