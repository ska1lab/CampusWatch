package com.campuswatch.module.knowledge.controller;

import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.security.CurrentActor;
import com.campuswatch.framework.web.trace.TraceIdFilter;
import com.campuswatch.module.knowledge.controller.vo.CreateQaAnswerRequest;
import com.campuswatch.module.knowledge.controller.vo.CreateQaResolutionRequest;
import com.campuswatch.module.knowledge.controller.vo.QaAnswerResponse;
import com.campuswatch.module.knowledge.controller.vo.QaResolutionVO;
import com.campuswatch.module.knowledge.service.QaAnswerService;
import com.campuswatch.module.knowledge.service.QaAnswerService.CreateQaAnswerResult;
import com.campuswatch.module.knowledge.service.QaAnswerService.CreateQaResolutionResult;
import com.campuswatch.module.knowledge.service.QaAnswerStatus;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

/**
 * Dual-mode (SSE + JSON fallback) grounded QA and admin conflict-resolution REST controller.
 */
@RestController
@RequestMapping("/api/v1/knowledge/answers")
public class KnowledgeQaController {

    private final QaAnswerService qaAnswerService;
    private final ObjectMapper objectMapper;

    public KnowledgeQaController(QaAnswerService qaAnswerService, ObjectMapper objectMapper) {
        this.qaAnswerService = qaAnswerService;
        this.objectMapper = objectMapper;
    }

    @PostMapping
    public void createAnswer(
            @CurrentActor AuthenticatedActor actor,
            @RequestHeader(value = HttpHeaders.ACCEPT, required = false) String acceptHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateQaAnswerRequest request,
            HttpServletRequest servletRequest,
            HttpServletResponse servletResponse)
            throws IOException {
        String traceId = TraceIdFilter.resolveTraceId(servletRequest);
        CreateQaAnswerResult result =
                qaAnswerService.createAnswer(actor, request, idempotencyKey, traceId);
        QaAnswerResponse answer = result.answer();
        String location = "/api/v1/knowledge/answers/" + answer.answerId();

        servletResponse.setHeader(HttpHeaders.LOCATION, location);
        servletResponse.setHeader(TraceIdFilter.TRACE_ID_HEADER, traceId);

        if (acceptsEventStream(acceptHeader)) {
            writeSseStream(servletResponse, answer, result.replayed());
        } else {
            servletResponse.setStatus(
                    result.replayed() ? HttpStatus.OK.value() : HttpStatus.CREATED.value());
            servletResponse.setCharacterEncoding(StandardCharsets.UTF_8.name());
            servletResponse.setContentType(MediaType.APPLICATION_JSON_VALUE);
            byte[] jsonBytes = objectMapper.writeValueAsBytes(answer);
            OutputStream out = servletResponse.getOutputStream();
            out.write(jsonBytes);
            out.flush();
        }
    }

    @GetMapping("/{answerId}")
    public QaAnswerResponse getAnswer(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable("answerId") UUID answerId) {
        return qaAnswerService.getAnswer(actor, answerId);
    }

    @PostMapping("/{answerId}/resolutions")
    public ResponseEntity<QaResolutionVO> createResolution(
            @CurrentActor AuthenticatedActor actor,
            @PathVariable("answerId") UUID answerId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateQaResolutionRequest request,
            HttpServletRequest servletRequest) {
        String traceId = TraceIdFilter.resolveTraceId(servletRequest);
        CreateQaResolutionResult result =
                qaAnswerService.createResolution(actor, answerId, request, idempotencyKey, traceId);
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(result.resolution());
    }

    private void writeSseStream(
            HttpServletResponse response, QaAnswerResponse answer, boolean replayed)
            throws IOException {
        response.setStatus(HttpStatus.OK.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("text/event-stream; charset=utf-8");
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache");
        response.setHeader("X-Accel-Buffering", "no");

        OutputStream out = response.getOutputStream();

        if (QaAnswerStatus.FAILED.name().equals(answer.status())) {
            Map<String, Object> errorPayload = new LinkedHashMap<>();
            errorPayload.put("answerId", answer.answerId().toString());
            errorPayload.put(
                    "code",
                    answer.errorCode() == null || answer.errorCode().isBlank()
                            ? ErrorCode.LLM_PROVIDER_ERROR
                            : answer.errorCode());
            errorPayload.put(
                    "message",
                    answer.errorMessage() == null || answer.errorMessage().isBlank()
                            ? "模型生成失败"
                            : answer.errorMessage());
            writeSseFrame(out, "error", errorPayload);
            return;
        }

        int chunkChars = qaAnswerService.sseChunkChars();
        for (String piece : splitByCodePoints(answer.answerText(), chunkChars)) {
            Map<String, Object> deltaPayload = new LinkedHashMap<>();
            deltaPayload.put("answerId", answer.answerId().toString());
            deltaPayload.put("content", piece);
            writeSseFrame(out, "delta", deltaPayload);
        }

        Map<String, Object> donePayload = new LinkedHashMap<>();
        donePayload.put("answerId", answer.answerId().toString());
        donePayload.put("status", answer.status());
        donePayload.put("replayed", replayed);
        Map<String, Object> usageMap = new LinkedHashMap<>();
        usageMap.put("promptTokens", answer.usage() == null ? 0 : answer.usage().promptTokens());
        usageMap.put(
                "completionTokens", answer.usage() == null ? 0 : answer.usage().completionTokens());
        donePayload.put("usage", usageMap);
        writeSseFrame(out, "done", donePayload);
    }

    private void writeSseFrame(OutputStream out, String eventName, Map<String, Object> data)
            throws IOException {
        String json = objectMapper.writeValueAsString(data);
        String frame = "event: " + eventName + "\ndata: " + json + "\n\n";
        out.write(frame.getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private static List<String> splitByCodePoints(String text, int maxCodePoints) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        int step = Math.max(1, maxCodePoints);
        List<String> chunks = new ArrayList<>();
        int length = text.length();
        int offset = 0;
        while (offset < length) {
            int count = 0;
            int end = offset;
            while (end < length && count < step) {
                int cp = text.codePointAt(end);
                end += Character.charCount(cp);
                count++;
            }
            chunks.add(text.substring(offset, end));
            offset = end;
        }
        return chunks;
    }

    private static boolean acceptsEventStream(String acceptHeader) {
        if (acceptHeader == null || acceptHeader.isBlank()) {
            return false;
        }
        return acceptHeader.toLowerCase(Locale.ROOT).contains(MediaType.TEXT_EVENT_STREAM_VALUE);
    }
}
