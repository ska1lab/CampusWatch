package com.campuswatch.framework.common.error;

/**
 * Standard CampusWatch error response envelope matching docs/contracts/README.md and auth.md.
 */
public record ApiErrorResponse(String code, String message, String traceId) {}
