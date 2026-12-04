package com.campuswatch.module.notice.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class DeliverySummaryRow {
    private UUID deliveryId;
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
    private String publishedByName;
    private Instant publishedAt;
    private Long totalRecipients;
    private Long readCount;
    private Long acknowledgedCount;

    public UUID getDeliveryId() {
        return deliveryId;
    }

    public void setDeliveryId(UUID deliveryId) {
        this.deliveryId = deliveryId;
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

    public String getPublishedByName() {
        return publishedByName;
    }

    public void setPublishedByName(String publishedByName) {
        this.publishedByName = publishedByName;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(Instant publishedAt) {
        this.publishedAt = publishedAt;
    }

    public Long getTotalRecipients() {
        return totalRecipients;
    }

    public void setTotalRecipients(Long totalRecipients) {
        this.totalRecipients = totalRecipients;
    }

    public Long getReadCount() {
        return readCount;
    }

    public void setReadCount(Long readCount) {
        this.readCount = readCount;
    }

    public Long getAcknowledgedCount() {
        return acknowledgedCount;
    }

    public void setAcknowledgedCount(Long acknowledgedCount) {
        this.acknowledgedCount = acknowledgedCount;
    }
}
