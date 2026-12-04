package com.campuswatch.module.notice.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class RecipientReceiptRow {
    private UUID accountId;
    private String login;
    private String displayName;
    private UUID campusAtPublish;
    private String campusCode;
    private String campusName;
    private String roleAtPublish;
    private Instant readAt;
    private Instant acknowledgedAt;

    public UUID getAccountId() {
        return accountId;
    }

    public void setAccountId(UUID accountId) {
        this.accountId = accountId;
    }

    public String getLogin() {
        return login;
    }

    public void setLogin(String login) {
        this.login = login;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public UUID getCampusAtPublish() {
        return campusAtPublish;
    }

    public void setCampusAtPublish(UUID campusAtPublish) {
        this.campusAtPublish = campusAtPublish;
    }

    public String getCampusCode() {
        return campusCode;
    }

    public void setCampusCode(String campusCode) {
        this.campusCode = campusCode;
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
