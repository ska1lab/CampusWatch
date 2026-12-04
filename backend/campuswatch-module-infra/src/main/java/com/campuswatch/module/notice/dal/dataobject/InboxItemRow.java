package com.campuswatch.module.notice.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class InboxItemRow {
    private UUID deliveryId;
    private UUID noticeId;
    private String noticeKind;
    private String deliveryKind;
    private Integer seq;
    private String title;
    private String body;
    private Boolean needsAck;
    private Instant publishedAt;
    private String publishedByName;
    private UUID campusAtPublish;
    private String campusName;
    private String roleAtPublish;
    private Instant readAt;
    private Instant acknowledgedAt;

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

    public String getNoticeKind() {
        return noticeKind;
    }

    public void setNoticeKind(String noticeKind) {
        this.noticeKind = noticeKind;
    }

    public String getDeliveryKind() {
        return deliveryKind;
    }

    public void setDeliveryKind(String deliveryKind) {
        this.deliveryKind = deliveryKind;
    }

    public Integer getSeq() {
        return seq;
    }

    public void setSeq(Integer seq) {
        this.seq = seq;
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

    public Boolean getNeedsAck() {
        return needsAck;
    }

    public void setNeedsAck(Boolean needsAck) {
        this.needsAck = needsAck;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(Instant publishedAt) {
        this.publishedAt = publishedAt;
    }

    public String getPublishedByName() {
        return publishedByName;
    }

    public void setPublishedByName(String publishedByName) {
        this.publishedByName = publishedByName;
    }

    public UUID getCampusAtPublish() {
        return campusAtPublish;
    }

    public void setCampusAtPublish(UUID campusAtPublish) {
        this.campusAtPublish = campusAtPublish;
    }

    public String getCampusName() {
        return campusName;
    }

    public void setCampusName(String campusName) {
        this.campusName = campusName;
    }

    public String getRoleAtPublish() {
        return roleAtPublish;
    }

    public void setRoleAtPublish(String roleAtPublish) {
        this.roleAtPublish = roleAtPublish;
    }

    public Instant getReadAt() {
        return readAt;
    }

    public void setReadAt(Instant readAt) {
        this.readAt = readAt;
    }

    public Instant getAcknowledgedAt() {
        return acknowledgedAt;
    }

    public void setAcknowledgedAt(Instant acknowledgedAt) {
        this.acknowledgedAt = acknowledgedAt;
    }
}
