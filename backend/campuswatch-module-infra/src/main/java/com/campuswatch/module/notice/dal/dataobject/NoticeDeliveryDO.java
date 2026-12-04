package com.campuswatch.module.notice.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class NoticeDeliveryDO {
    private UUID id;
    private UUID noticeId;
    private Integer seq;
    private String kind;
    private UUID parentDeliveryId;
    private String title;
    private String body;
    private String audienceRule;
    private Boolean needsAck;
    private UUID confirmationId;
    private UUID publishedBy;
    private Instant publishedAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getNoticeId() {
        return noticeId;
    }

    public void setNoticeId(UUID noticeId) {
        this.noticeId = noticeId;
    }

    public Integer getSeq() {
        return seq;
    }

    public void setSeq(Integer seq) {
        this.seq = seq;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public UUID getParentDeliveryId() {
        return parentDeliveryId;
    }

    public void setParentDeliveryId(UUID parentDeliveryId) {
        this.parentDeliveryId = parentDeliveryId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getBody() {
        return body;
    }

    public void setBody(String body) {
        this.body = body;
    }

    public String getAudienceRule() {
        return audienceRule;
    }

    public void setAudienceRule(String audienceRule) {
        this.audienceRule = audienceRule;
    }

    public Boolean getNeedsAck() {
        return needsAck;
    }

    public void setNeedsAck(Boolean needsAck) {
        this.needsAck = needsAck;
    }

    public UUID getConfirmationId() {
        return confirmationId;
    }

    public void setConfirmationId(UUID confirmationId) {
        this.confirmationId = confirmationId;
    }

    public UUID getPublishedBy() {
        return publishedBy;
    }

    public void setPublishedBy(UUID publishedBy) {
        this.publishedBy = publishedBy;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(Instant publishedAt) {
        this.publishedAt = publishedAt;
    }
}
