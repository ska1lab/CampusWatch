package com.campuswatch.module.assistance.controller;

import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.json.JsonCodec;
import com.campuswatch.framework.web.security.CurrentActor;
import com.campuswatch.framework.web.trace.TraceIdFilter;
import com.campuswatch.module.assistance.controller.vo.AssistantRunResponse;
import com.campuswatch.module.assistance.controller.vo.CreateAssistantRunRequest;
import com.campuswatch.module.assistance.service.AssistantRunService;
import com.campuswatch.module.assistance.service.AssistantRunService.CreateAssistantRunResult;
import com.campuswatch.module.assistance.service.AssistantRunStatus;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Dual-mode (SSE + JSON fallback) REST controller for read-only agent orchestration runs.
 */
@RestController
@RequestMapping("/api/v1/assistant/runs")
public class AssistantRunController {

    private final AssistantRunService assistantRunService;
    private final JsonCodec jsonCodec;

    public AssistantRunController(AssistantRunService assistantRunService, JsonCodec jsonCodec) {
        this.assistantRunService = assistantRunService;
        this.jsonCodec = jsonCodec;
    }

    @PostMapping
    public void createRun(
            @CurrentActor AuthenticatedActor actor,
            @RequestHeader(value = HttpHeaders.ACCEPT, required = false) String acceptHeader,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateAssistantRunRequest request,
            HttpServletRequest servletRequest,
            HttpServletResponse servletResponse)
            throws IOException {
        String traceId = TraceIdFilter.resolveTraceId(servletRequest);
        CreateAssistantRunResult result =
                assistantRunService.createRun(actor, request, idempotencyKey, traceId);
        AssistantRunResponse run = result.run();
        String location = "/api/v1/assistant/runs/" + run.runId();

        servletResponse.setHeader(HttpHeaders.LOCATION, location);
        servletResponse.setHeader(TraceIdFilter.TRACE_ID_HEADER, traceId);

        if (acceptsEventStream(acceptHeader)) {
            writeSseStream(servletResponse, run, result.replayed());
        } else {
            servletResponse.setStatus(
                    result.replayed() ? HttpStatus.OK.value() : HttpStatus.CREATED.value());
            servletResponse.setCharacterEncoding(StandardCharsets.UTF_8.name());
            servletResponse.setContentType(MediaType.APPLICATION_JSON_VALUE);
            byte[] jsonBytes = jsonCodec.writeValueAsBytes(run);
            OutputStream out = servletResponse.getOutputStream();
            out.write(jsonBytes);
            out.flush();
        }
    }

    @GetMapping("/{runId}")
    public AssistantRunResponse getRun(
            @CurrentActor AuthenticatedActor actor, @PathVariable("runId") UUID runId) {
        return assistantRunService.getRun(actor, runId);
    }

    private void writeSseStream(
            HttpServletResponse response, AssistantRunResponse run, boolean replayed)
            throws IOException {
        response.setStatus(HttpStatus.OK.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("text/event-stream; charset=utf-8");
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache");
        response.setHeader("X-Accel-Buffering", "no");

        OutputStream out = response.getOutputStream();

        if (AssistantRunStatus.FAILED.name().equals(run.status())) {
            Map<String, Object> errorPayload = new LinkedHashMap<>();
            errorPayload.put("runId", run.runId().toString());
            errorPayload.put(
                    "code",
                    run.errorCode() == null || run.errorCode().isBlank()
                            ? ErrorCode.LLM_PROVIDER_ERROR
                            : run.errorCode());
            if (run.failureStep() != null) {
                errorPayload.put("failureStep", run.failureStep());
            }
            errorPayload.put(
                    "message",
                    run.errorMessage() == null || run.errorMessage().isBlank()
                            ? "智能体执行失败，请重试或手工拟稿"
                            : run.errorMessage());
            writeSseFrame(out, "error", errorPayload);
            return;
        }

        int chunkChars = assistantRunService.sseChunkChars();
        for (String piece : splitByCodePoints(run.summaryText(), chunkChars)) {
            Map<String, Object> deltaPayload = new LinkedHashMap<>();
            deltaPayload.put("runId", run.runId().toString());
            deltaPayload.put("content", piece);
            writeSseFrame(out, "delta", deltaPayload);
        }

        Map<String, Object> donePayload = new LinkedHashMap<>();
        donePayload.put("runId", run.runId().toString());
        donePayload.put("status", run.status());
        donePayload.put("replayed", replayed);
        donePayload.put(
                "generatedDraftIds",
                run.generatedDraftIds().stream().map(UUID::toString).toList());
        Map<String, Object> usageMap = new LinkedHashMap<>();
        usageMap.put("promptTokens", run.usage() == null ? 0 : run.usage().promptTokens());
        usageMap.put("completionTokens", run.usage() == null ? 0 : run.usage().completionTokens());
        donePayload.put("usage", usageMap);
        writeSseFrame(out, "done", donePayload);
    }

    private void writeSseFrame(OutputStream out, String eventName, Map<String, Object> data)
            throws IOException {
        String json = jsonCodec.writeValueAsString(data);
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
