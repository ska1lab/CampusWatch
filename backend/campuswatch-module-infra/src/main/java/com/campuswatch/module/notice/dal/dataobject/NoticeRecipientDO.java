package com.campuswatch.module.notice.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class NoticeRecipientDO {
    private UUID deliveryId;
    private UUID accountId;
    private UUID campusAtPublish;
    private String roleAtPublish;
    private Instant readAt;
    private Instant acknowledgedAt;

    public UUID getDeliveryId() {
        return deliveryId;
    }

    public void setDeliveryId(UUID deliveryId) {
        this.deliveryId = deliveryId;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public void setAccountId(UUID accountId) {
        this.accountId = accountId;
    }

    public UUID getCampusAtPublish() {
        return campusAtPublish;
    }

    public void setCampusAtPublish(UUID campusAtPublish) {
        this.campusAtPublish = campusAtPublish;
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
