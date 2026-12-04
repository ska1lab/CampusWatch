package com.campuswatch.framework.web.error;

import com.campuswatch.framework.common.error.ApiErrorResponse;
import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.web.trace.TraceIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * Translates domain and validation exceptions into the frozen CampusWatch error envelope.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiErrorResponse> handleBizException(
            BizException ex, HttpServletRequest request) {
        return ResponseEntity.status(ex.getHttpStatus())
                .body(
                        new ApiErrorResponse(
                                ex.getCode(), ex.getMessage(), TraceIdFilter.resolveTraceId(request)));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpServletRequest request) {
        FieldError fieldError = ex.getBindingResult().getFieldError();
        String message =
                fieldError != null && fieldError.getDefaultMessage() != null
                        ? fieldError.getField() + ": " + fieldError.getDefaultMessage()
                        : "请求参数校验失败";
        return ResponseEntity.status(422)
                .body(
                        new ApiErrorResponse(
                                ErrorCode.VALIDATION_ERROR,
                                message,
                                TraceIdFilter.resolveTraceId(request)));
    }

    @ExceptionHandler({
        HttpMessageNotReadableException.class,
        MissingServletRequestParameterException.class,
        MethodArgumentTypeMismatchException.class,
        ConstraintViolationException.class
    })
    public ResponseEntity<ApiErrorResponse> handleBadInput(
            Exception ex, HttpServletRequest request) {
        return ResponseEntity.status(422)
                .body(
                        new ApiErrorResponse(
                                ErrorCode.VALIDATION_ERROR,
                                "请求参数格式不正确",
                                TraceIdFilter.resolveTraceId(request)));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(
            Exception ex, HttpServletRequest request) {
        String traceId = TraceIdFilter.resolveTraceId(request);
        log.error("Unhandled exception [traceId={}]", traceId, ex);
        return ResponseEntity.status(500)
                .body(new ApiErrorResponse(ErrorCode.INTERNAL_ERROR, "服务端内部错误", traceId));
    }
}
