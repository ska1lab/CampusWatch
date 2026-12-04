package com.campuswatch.framework.common.error;

/**
 * Domain/application exception carrying an explicit HTTP status and contract error code.
 */
public class BizException extends RuntimeException {

    private final int httpStatus;
    private final String code;

    public BizException(int httpStatus, String code, String message) {
        super(message);
        this.httpStatus = httpStatus;
        this.code = code;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    public String getCode() {
        return code;
    }

    public static BizException unauthenticated(String message) {
        return new BizException(401, ErrorCode.UNAUTHENTICATED, message);
    }

    public static BizException invalidCredentials(String message) {
        return new BizException(401, ErrorCode.INVALID_CREDENTIALS, message);
    }

    public static BizException accountDisabled(String message) {
        return new BizException(403, ErrorCode.ACCOUNT_DISABLED, message);
    }

    public static BizException forbidden(String message) {
        return new BizException(403, ErrorCode.FORBIDDEN, message);
    }

    public static BizException notFound(String message) {
        return new BizException(404, ErrorCode.NOT_FOUND, message);
    }

    public static BizException validationError(String message) {
        return new BizException(422, ErrorCode.VALIDATION_ERROR, message);
    }

    public static BizException conflict(String code, String message) {
        return new BizException(409, code, message);
    }
}
