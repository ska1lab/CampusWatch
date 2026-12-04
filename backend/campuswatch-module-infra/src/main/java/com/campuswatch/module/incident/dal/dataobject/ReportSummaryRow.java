package com.campuswatch.module.incident.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class ReportSummaryRow {

    private UUID reportId;
    private UUID reporterId;
    private String reporterName;
    private UUID occurredCampusId;
    private String occurredCampusCode;
    private String occurredCampusName;
    private String location;
    private String description;
    private Instant observedAt;
    private Instant submittedAt;
    private UUID sourceDeliveryId;
    private UUID sourceNoticeId;
    private String sourceNoticeTitle;
    private String sourceNoticeKind;
    private Integer sourceDeliverySeq;
    private Instant sourceDeliveryPublishedAt;
    private String reviewStatus;
    private String reviewReason;
    private UUID reviewedBy;
    private String reviewedByName;
    private Instant reviewedAt;
    private UUID currentLinkId;
    private UUID currentIncidentId;
    private UUID currentIncidentCampusId;
    private String currentIncidentCampusName;
    private String currentIncidentPhase;
    private String currentIncidentRisk;
    private Instant currentIncidentAcceptedAt;
    private String currentIncidentPrimaryWarningTitle;
    private Instant currentLinkedAt;
    private String currentLinkReason;
    private Long attachmentCount;
    private Long supplementCount;
    private Long version;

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

    public UUID getOccurredCampusId() {
        return occurredCampusId;
    }

    public void setOccurredCampusId(UUID occurredCampusId) {
        this.occurredCampusId = occurredCampusId;
    }

    public String getOccurredCampusCode() {
        return occurredCampusCode;
    }

    public void setOccurredCampusCode(String occurredCampusCode) {
        this.occurredCampusCode = occurredCampusCode;
    }

    public String getOccurredCampusName() {
        return occurredCampusName;
    }

    public void setOccurredCampusName(String occurredCampusName) {
        this.occurredCampusName = occurredCampusName;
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

    public String getSourceNoticeKind() {
        return sourceNoticeKind;
    }

    public void setSourceNoticeKind(String sourceNoticeKind) {
        this.sourceNoticeKind = sourceNoticeKind;
    }

    public Integer getSourceDeliverySeq() {
        return sourceDeliverySeq;
    }

    public void setSourceDeliverySeq(Integer sourceDeliverySeq) {
        this.sourceDeliverySeq = sourceDeliverySeq;
    }

    public Instant getSourceDeliveryPublishedAt() {
        return sourceDeliveryPublishedAt;
    }

    public void setSourceDeliveryPublishedAt(Instant sourceDeliveryPublishedAt) {
        this.sourceDeliveryPublishedAt = sourceDeliveryPublishedAt;
    }

    public String getReviewStatus() {
        return reviewStatus;
    }

    public void setReviewStatus(String reviewStatus) {
        this.reviewStatus = reviewStatus;
    }

    public String getReviewReason() {
        return reviewReason;
    }

    public void setReviewReason(String reviewReason) {
        this.reviewReason = reviewReason;
    }

    public UUID getReviewedBy() {
        return reviewedBy;
    }

    public void setReviewedBy(UUID reviewedBy) {
        this.reviewedBy = reviewedBy;
    }

    public String getReviewedByName() {
        return reviewedByName;
    }

    public void setReviewedByName(String reviewedByName) {
        this.reviewedByName = reviewedByName;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public void setReviewedAt(Instant reviewedAt) {
        this.reviewedAt = reviewedAt;
    }

    public UUID getCurrentLinkId() {
        return currentLinkId;
    }

    public void setCurrentLinkId(UUID currentLinkId) {
        this.currentLinkId = currentLinkId;
    }

    public UUID getCurrentIncidentId() {
        return currentIncidentId;
    }

    public void setCurrentIncidentId(UUID currentIncidentId) {
        this.currentIncidentId = currentIncidentId;
    }

    public UUID getCurrentIncidentCampusId() {
        return currentIncidentCampusId;
    }

    public void setCurrentIncidentCampusId(UUID currentIncidentCampusId) {
        this.currentIncidentCampusId = currentIncidentCampusId;
    }

    public String getCurrentIncidentCampusName() {
        return currentIncidentCampusName;
    }

    public void setCurrentIncidentCampusName(String currentIncidentCampusName) {
        this.currentIncidentCampusName = currentIncidentCampusName;
    }

    public String getCurrentIncidentPhase() {
        return currentIncidentPhase;
    }

    public void setCurrentIncidentPhase(String currentIncidentPhase) {
        this.currentIncidentPhase = currentIncidentPhase;
    }

    public String getCurrentIncidentRisk() {
        return currentIncidentRisk;
    }

    public void setCurrentIncidentRisk(String currentIncidentRisk) {
        this.currentIncidentRisk = currentIncidentRisk;
    }

    public Instant getCurrentIncidentAcceptedAt() {
        return currentIncidentAcceptedAt;
    }

    public void setCurrentIncidentAcceptedAt(Instant currentIncidentAcceptedAt) {
        this.currentIncidentAcceptedAt = currentIncidentAcceptedAt;
    }

    public String getCurrentIncidentPrimaryWarningTitle() {
        return currentIncidentPrimaryWarningTitle;
    }

    public void setCurrentIncidentPrimaryWarningTitle(String currentIncidentPrimaryWarningTitle) {
        this.currentIncidentPrimaryWarningTitle = currentIncidentPrimaryWarningTitle;
    }

    public Instant getCurrentLinkedAt() {
        return currentLinkedAt;
    }

    public void setCurrentLinkedAt(Instant currentLinkedAt) {
        this.currentLinkedAt = currentLinkedAt;
    }

    public String getCurrentLinkReason() {
        return currentLinkReason;
    }

    public void setCurrentLinkReason(String currentLinkReason) {
        this.currentLinkReason = currentLinkReason;
    }

    public Long getAttachmentCount() {
        return attachmentCount;
    }

    public void setAttachmentCount(Long attachmentCount) {
        this.attachmentCount = attachmentCount;
    }

    public Long getSupplementCount() {
        return supplementCount;
    }

    public void setSupplementCount(Long supplementCount) {
        this.supplementCount = supplementCount;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }
}
