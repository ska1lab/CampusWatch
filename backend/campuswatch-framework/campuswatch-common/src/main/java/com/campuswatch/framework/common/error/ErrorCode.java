package com.campuswatch.framework.common.error;

/**
 * Shared business and transport error codes across CampusWatch domains.
 */
public final class ErrorCode {

    public static final String UNAUTHENTICATED = "UNAUTHENTICATED";
    public static final String INVALID_CREDENTIALS = "INVALID_CREDENTIALS";
    public static final String ACCOUNT_DISABLED = "ACCOUNT_DISABLED";
    public static final String FORBIDDEN = "FORBIDDEN";
    public static final String NOT_FOUND = "NOT_FOUND";
    public static final String VALIDATION_ERROR = "VALIDATION_ERROR";
    public static final String IDEMPOTENCY_CONFLICT = "IDEMPOTENCY_CONFLICT";
    public static final String VERSION_CONFLICT = "VERSION_CONFLICT";
    public static final String STALE_CONFIRMATION = "STALE_CONFIRMATION";
    public static final String ACK_NOT_REQUIRED = "ACK_NOT_REQUIRED";
    public static final String INDEX_NOT_READY = "INDEX_NOT_READY";
    public static final String QA_RESOLUTION_NOT_APPLICABLE = "QA_RESOLUTION_NOT_APPLICABLE";
    public static final String INCIDENT_NOT_GRADED = "INCIDENT_NOT_GRADED";
    public static final String RESPONDER_INELIGIBLE = "RESPONDER_INELIGIBLE";
    public static final String CLOSURE_PRECONDITION_FAILED = "CLOSURE_PRECONDITION_FAILED";
    public static final String TOOL_TIMEOUT = "TOOL_TIMEOUT";
    public static final String LLM_TIMEOUT = "LLM_TIMEOUT";
    public static final String LLM_PROVIDER_ERROR = "LLM_PROVIDER_ERROR";
    public static final String INTERNAL_ERROR = "INTERNAL_ERROR";

    private ErrorCode() {}
}
