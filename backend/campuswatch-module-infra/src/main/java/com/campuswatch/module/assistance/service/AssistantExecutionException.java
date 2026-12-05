package com.campuswatch.module.assistance.service;

/**
 * Thrown when an assistant read-only tool or LLM synthesis step fails (e.g., TOOL_TIMEOUT,
 * LLM_TIMEOUT, LLM_PROVIDER_ERROR) so the run is persisted as FAILED with preserved verified
 * materials and tool-call logs.
 */
public class AssistantExecutionException extends RuntimeException {

    private final String failureStep;
    private final String errorCode;

    public AssistantExecutionException(String failureStep, String errorCode, String message) {
        super(message);
        this.failureStep = failureStep;
        this.errorCode = errorCode;
    }

    public AssistantExecutionException(
            String failureStep, String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.failureStep = failureStep;
        this.errorCode = errorCode;
    }

    public String getFailureStep() {
        return failureStep;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
