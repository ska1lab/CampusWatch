package com.campuswatch.framework.web.error;

import com.campuswatch.framework.common.error.ApiErrorResponse;
import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.file.FileSecurityValidator;
import com.campuswatch.framework.common.file.FileValidationException;
import com.campuswatch.framework.web.trace.TraceIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolationException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

/**
 * Translates domain and validation exceptions into the frozen CampusWatch error envelope.
 * Also handles clients that sent {@code Accept: text/event-stream} so pre-stream 4xx/5xx errors
 * always return a parseable JSON envelope instead of HTTP 406.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiErrorResponse> handleBizException(
            BizException ex, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        return respond(ex.getHttpStatus(), ex.getCode(), ex.getMessage(), request, response);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex,
            HttpServletRequest request,
            HttpServletResponse response)
            throws IOException {
        FieldError fieldError = ex.getBindingResult().getFieldError();
        String message =
                fieldError != null && fieldError.getDefaultMessage() != null
                        ? fieldError.getField() + ": " + fieldError.getDefaultMessage()
                        : "请求参数校验失败";
        return respond(422, ErrorCode.VALIDATION_ERROR, message, request, response);
    }

    @ExceptionHandler(FileValidationException.class)
    public ResponseEntity<ApiErrorResponse> handleFileValidation(
            FileValidationException ex, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        return respond(422, ex.getCode(), ex.getMessage(), request, response);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiErrorResponse> handleMaxUploadSize(
            MaxUploadSizeExceededException ex,
            HttpServletRequest request,
            HttpServletResponse response)
            throws IOException {
        return respond(
                422,
                FileSecurityValidator.CODE_FILE_SIZE_INVALID,
                "上传文件超过最大体积限制（10MB）",
                request,
                response);
    }

    @ExceptionHandler({
        HttpMessageNotReadableException.class,
        MissingServletRequestParameterException.class,
        MissingServletRequestPartException.class,
        MethodArgumentTypeMismatchException.class,
        ConstraintViolationException.class
    })
    public ResponseEntity<ApiErrorResponse> handleBadInput(
            Exception ex, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        return respond(422, ErrorCode.VALIDATION_ERROR, "请求参数格式不正确", request, response);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(
            Exception ex, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        String traceId = TraceIdFilter.resolveTraceId(request);
        log.error("Unhandled exception [traceId={}]", traceId, ex);
        return respond(500, ErrorCode.INTERNAL_ERROR, "服务端内部错误", request, response);
    }

    private ResponseEntity<ApiErrorResponse> respond(
            int status,
            String code,
            String message,
            HttpServletRequest request,
            HttpServletResponse response)
            throws IOException {
        String traceId = TraceIdFilter.resolveTraceId(request);
        if (isSseOnlyAccept(request) && response != null && !response.isCommitted()) {
            response.setStatus(status);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setHeader(TraceIdFilter.TRACE_ID_HEADER, traceId);
            String body =
                    "{\"code\":\""
                            + escapeJson(code)
                            + "\",\"message\":\""
                            + escapeJson(message)
                            + "\",\"traceId\":\""
                            + escapeJson(traceId)
                            + "\"}";
            response.getWriter().write(body);
            response.getWriter().flush();
            return null;
        }
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ApiErrorResponse(code, message, traceId));
    }

    private static boolean isSseOnlyAccept(HttpServletRequest request) {
        if (request == null) {
            return false;
        }
        String accept = request.getHeader(HttpHeaders.ACCEPT);
        if (accept == null || accept.isBlank()) {
            return false;
        }
        String lower = accept.toLowerCase(Locale.ROOT);
        return lower.contains(MediaType.TEXT_EVENT_STREAM_VALUE)
                && !lower.contains(MediaType.APPLICATION_JSON_VALUE)
                && !lower.contains("*/*");
    }

    private static String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }
}
