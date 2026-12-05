package com.campuswatch.module.assistance.controller.vo;

import java.util.Map;

public record AssistantToolCallVO(
        int sequence,
        String toolName,
        Map<String, Object> sanitizedArgs,
        String outcome,
        Map<String, Object> resultSummary,
        String errorCode,
        String errorMessage,
        String occurredAt) {}
