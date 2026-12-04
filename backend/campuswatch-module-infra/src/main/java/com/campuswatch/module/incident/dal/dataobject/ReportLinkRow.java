package com.campuswatch.module.incident.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class ReportLinkRow {

    private UUID linkId;
    private UUID reportId;
    private UUID reporterId;
    private String reporterName;
    private String location;
    private String description;
    private Instant observedAt;
    private Instant submittedAt;
    private UUID sourceDeliveryId;
    private UUID sourceNoticeId;
    private String sourceNoticeTitle;
    private Instant linkedAt;
    private String linkReason;

    public UUID getLinkId() {
        return linkId;
    }

    public void setLinkId(UUID linkId) {
        this.linkId = linkId;
    }

    public UUID getReportId() {
        return reportId;
    }

    public void setReportId(UUID reportId) {
        this.reportId = reportId;
    }

    public UUID getReporterId() {
        return reporterId;
    }

    public void setReporterId(UUID reporterId) {
        this.reporterId = reporterId;
    }

    public String getReporterName() {
        return reporterName;
    }

    public void setReporterName(String reporterName) {
        this.reporterName = reporterName;
    }

    public String getLocation() {
        return location;
    }

    public void setLocation(String location) {
        this.location = location;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Instant getObservedAt() {
        return observedAt;
    }

    public void setObservedAt(Instant observedAt) {
        this.observedAt = observedAt;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public void setSubmittedAt(Instant submittedAt) {
        this.submittedAt = submittedAt;
    }

    public UUID getSourceDeliveryId() {
        return sourceDeliveryId;
    }

    public void setSourceDeliveryId(UUID sourceDeliveryId) {
        this.sourceDeliveryId = sourceDeliveryId;
    }

    public UUID getSourceNoticeId() {
        return sourceNoticeId;
    }

    public void setSourceNoticeId(UUID sourceNoticeId) {
        this.sourceNoticeId = sourceNoticeId;
    }

    public String getSourceNoticeTitle() {
        return sourceNoticeTitle;
    }

    public void setSourceNoticeTitle(String sourceNoticeTitle) {
        this.sourceNoticeTitle = sourceNoticeTitle;
    }

    public Instant getLinkedAt() {
        return linkedAt;
    }

    public void setLinkedAt(Instant linkedAt) {
        this.linkedAt = linkedAt;
    }

    public String getLinkReason() {
        return linkReason;
    }

    public void setLinkReason(String linkReason) {
        this.linkReason = linkReason;
    }
}
