package com.campuswatch.module.knowledge.service;

/**
 * Thrown by {@link QaSynthesisPort} when model invocation fails or times out so the caller can
 * persist a {@code FAILED} {@code qa_answer} record and emit a terminal SSE {@code error} frame.
 */
public class QaGenerationException extends RuntimeException {

    private final String errorCode;

    public QaGenerationException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public QaGenerationException(String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
