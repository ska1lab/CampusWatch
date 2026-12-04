package com.campuswatch.framework.common.file;

/**
 * Exception raised when an uploaded file fails security or format validation.
 */
public class FileValidationException extends RuntimeException {

    private final String code;

    public FileValidationException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
