package com.campuswatch.module.notice.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class NoticeListRow {
    private UUID noticeId;
    private String kind;
    private String title;
    private UUID issuedBy;
    private String issuedByName;
    private Instant firstPublishedAt;
    private Long version;
    private UUID latestDeliveryId;
    private Integer latestSeq;
    private String latestDeliveryKind;
    private Boolean needsAck;
    private String audienceRule;
    private Long totalRecipients;
    private Long readCount;
    private Long acknowledgedCount;

    public UUID getNoticeId() {
        return noticeId;
    }

    public void setNoticeId(UUID noticeId) {
        this.noticeId = noticeId;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public UUID getIssuedBy() {
        return issuedBy;
    }

    public void setIssuedBy(UUID issuedBy) {
        this.issuedBy = issuedBy;
    }

    public String getIssuedByName() {
        return issuedByName;
    }

    public void setIssuedByName(String issuedByName) {
        this.issuedByName = issuedByName;
    }

    public Instant getFirstPublishedAt() {
        return firstPublishedAt;
    }

    public void setFirstPublishedAt(Instant firstPublishedAt) {
        this.firstPublishedAt = firstPublishedAt;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    public UUID getLatestDeliveryId() {
        return latestDeliveryId;
    }

    public void setLatestDeliveryId(UUID latestDeliveryId) {
        this.latestDeliveryId = latestDeliveryId;
    }

    public Integer getLatestSeq() {
        return latestSeq;
    }

    public void setLatestSeq(Integer latestSeq) {
        this.latestSeq = latestSeq;
    }

    public String getLatestDeliveryKind() {
        return latestDeliveryKind;
    }

    public void setLatestDeliveryKind(String latestDeliveryKind) {
        this.latestDeliveryKind = latestDeliveryKind;
    }

    public Boolean getNeedsAck() {
        return needsAck;
    }

    public void setNeedsAck(Boolean needsAck) {
        this.needsAck = needsAck;
    }

    public String getAudienceRule() {
        return audienceRule;
    }

    public void setAudienceRule(String audienceRule) {
        this.audienceRule = audienceRule;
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
