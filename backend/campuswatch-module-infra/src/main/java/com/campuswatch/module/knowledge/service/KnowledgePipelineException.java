package com.campuswatch.module.knowledge.service;

public class KnowledgePipelineException extends RuntimeException {

    private final KnowledgeFailureStep step;

    public KnowledgePipelineException(KnowledgeFailureStep step, String message) {
        super(message);
        this.step = step;
    }

    public KnowledgePipelineException(KnowledgeFailureStep step, String message, Throwable cause) {
        super(message, cause);
        this.step = step;
    }

    public KnowledgeFailureStep getStep() {
        return step;
    }
}
