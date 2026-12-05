package com.campuswatch.module.incident.dal.dataobject;

import java.time.Instant;
import java.util.UUID;

public class TaskFeedbackDO {
    private UUID id;
    private UUID taskId;
    private UUID authorId;
    private String kind;
    private Instant submittedAt;
    private String content;
    private Long assignmentVersion;
    private Long taskVersion;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getTaskId() {
        return taskId;
    }

    public void setTaskId(UUID taskId) {
        this.taskId = taskId;
    }

    public UUID getAuthorId() {
        return authorId;
    }

    public void setAuthorId(UUID authorId) {
        this.authorId = authorId;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public void setSubmittedAt(Instant submittedAt) {
        this.submittedAt = submittedAt;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public Long getAssignmentVersion() {
        return assignmentVersion;
    }

    public void setAssignmentVersion(Long assignmentVersion) {
        this.assignmentVersion = assignmentVersion;
    }

    public Long getTaskVersion() {
        return taskVersion;
    }

    public void setTaskVersion(Long taskVersion) {
        this.taskVersion = taskVersion;
    }
}
