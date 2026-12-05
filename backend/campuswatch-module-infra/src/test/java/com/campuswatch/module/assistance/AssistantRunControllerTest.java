package com.campuswatch.module.assistance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.config.WebFrameworkAutoConfiguration;
import com.campuswatch.framework.web.security.SessionAuthenticator;
import com.campuswatch.module.assistance.controller.AssistantRunController;
import com.campuswatch.module.assistance.controller.vo.AssistantRunResponse;
import com.campuswatch.module.assistance.controller.vo.AssistantToolCallVO;
import com.campuswatch.module.assistance.controller.vo.AssistantUsageVO;
import com.campuswatch.module.assistance.controller.vo.AssistantVerifiedMaterialVO;
import com.campuswatch.module.assistance.service.AssistantRunService;
import com.campuswatch.module.assistance.service.AssistantRunService.CreateAssistantRunResult;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@WebMvcTest(AssistantRunController.class)
@Import(WebFrameworkAutoConfiguration.class)
class AssistantRunControllerTest {

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final UUID ADMIN_ID = UUID.fromString("22222222-2222-4222-8222-000000000002");
    private static final UUID INCIDENT_ID = UUID.fromString("cccccccc-cccc-4ccc-8ccc-000000000001");
    private static final UUID RUN_ID = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID DRAFT_ID = UUID.fromString("55555555-5555-4555-8555-000000000010");

    @Autowired private MockMvc mockMvc;

    @MockitoBean private SessionAuthenticator sessionAuthenticator;

    @MockitoBean private AssistantRunService assistantRunService;

    private void mockAdmin() {
        AuthenticatedActor actor =
                new AuthenticatedActor(
                        ADMIN_ID,
                        "admin.east",
                        "李华",
                        ActorRole.DUTY_ADMIN,
                        EAST_ID,
                        Set.of(EAST_ID),
                        UUID.randomUUID(),
                        Instant.parse("2026-12-05T12:00:00Z"));
        when(sessionAuthenticator.authenticate("admin-token")).thenReturn(Optional.of(actor));
    }

    @Test
    void streamsUtf8SseDeltaAndSingleDoneFrameWithLocationHeader() throws Exception {
        mockAdmin();
        AssistantRunResponse run =
                sampleCompletedRun("已完成东校区积水现场整理并生成任务派发草案（正式任务增量为 0）。");
        when(assistantRunService.createRun(any(), any(), eq("run-sse-1"), any()))
                .thenReturn(new CreateAssistantRunResult(run, false));
        when(assistantRunService.sseChunkChars()).thenReturn(10);

        MvcResult res =
                mockMvc.perform(
                                post("/api/v1/assistant/runs")
                                        .header("Authorization", "Bearer admin-token")
                                        .header("Accept", MediaType.TEXT_EVENT_STREAM_VALUE)
                                        .header("Idempotency-Key", "run-sse-1")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"contextType\":\"INCIDENT\",\"contextId\":\""
                                                        + INCIDENT_ID
                                                        + "\",\"mode\":\"DRAFT_TASKS\"}"))
                        .andExpect(status().isOk())
                        .andExpect(header().string("Location", "/api/v1/assistant/runs/" + RUN_ID))
                        .andExpect(header().string("Cache-Control", "no-cache"))
                        .andExpect(content().contentType("text/event-stream;charset=utf-8"))
                        .andReturn();

        String body = res.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body).contains("event: delta\n");
        assertThat(body).contains("event: done\n");
        assertThat(body).doesNotContain("event: error\n");
        assertThat(body).contains(DRAFT_ID.toString());
        assertThat(body).contains("已完成东校区积水现场");
    }

    @Test
    void emitsSingleErrorFrameWithFailureStepWhenToolTimesOut() throws Exception {
        mockAdmin();
        AssistantRunResponse failed =
                new AssistantRunResponse(
                        RUN_ID,
                        ADMIN_ID,
                        null,
                        "INCIDENT",
                        INCIDENT_ID,
                        EAST_ID,
                        "DRAFT_TASKS",
                        "FAILED",
                        "中断",
                        List.of(),
                        List.of(
                                new AssistantVerifiedMaterialVO(
                                        "INCIDENT_SUMMARY", INCIDENT_ID.toString(), "东门积水", "积水30cm")),
                        List.of(),
                        List.of(),
                        "deterministic-assistant-v1",
                        "assistant-s06-v1",
                        new AssistantUsageVO(0, 0),
                        "search_active_clauses",
                        ErrorCode.TOOL_TIMEOUT,
                        "知识检索工具调用超时",
                        "2026-12-05T09:00:00Z",
                        "2026-12-05T09:00:02Z");
        when(assistantRunService.createRun(any(), any(), any(), any()))
                .thenReturn(new CreateAssistantRunResult(failed, false));

        MvcResult res =
                mockMvc.perform(
                                post("/api/v1/assistant/runs")
                                        .header("Authorization", "Bearer admin-token")
                                        .header("Accept", MediaType.TEXT_EVENT_STREAM_VALUE)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"contextType\":\"INCIDENT\",\"contextId\":\""
                                                        + INCIDENT_ID
                                                        + "\",\"mode\":\"DRAFT_TASKS\"}"))
                        .andExpect(status().isOk())
                        .andExpect(header().string("Location", "/api/v1/assistant/runs/" + RUN_ID))
                        .andReturn();

        String body = res.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body).contains("event: error\n");
        assertThat(body).contains("\"code\":\"TOOL_TIMEOUT\"");
        assertThat(body).contains("\"failureStep\":\"search_active_clauses\"");
        assertThat(body).doesNotContain("event: done\n");
    }

    @Test
    void supportsJsonFallbackAndPreStreamForbiddenErrorEnvelope() throws Exception {
        mockAdmin();
        AssistantRunResponse run = sampleCompletedRun("整理完成。");
        when(assistantRunService.createRun(any(), any(), eq("run-json-1"), any()))
                .thenReturn(new CreateAssistantRunResult(run, false));
        when(assistantRunService.getRun(any(), eq(RUN_ID))).thenReturn(run);

        mockMvc.perform(
                        post("/api/v1/assistant/runs")
                                .header("Authorization", "Bearer admin-token")
                                .header("Accept", MediaType.APPLICATION_JSON_VALUE)
                                .header("Idempotency-Key", "run-json-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"contextType\":\"INCIDENT\",\"contextId\":\""
                                                + INCIDENT_ID
                                                + "\",\"mode\":\"DRAFT_TASKS\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/assistant/runs/" + RUN_ID))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.generatedDraftIds[0]").value(DRAFT_ID.toString()));

        mockMvc.perform(
                        get("/api/v1/assistant/runs/{id}", RUN_ID)
                                .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.toolCalls[0].toolName").value("get_incident_summary"));

        when(assistantRunService.createRun(any(), any(), eq("forbidden-key"), any()))
                .thenThrow(BizException.forbidden("处置人员无权发起智能体编排运行"));

        mockMvc.perform(
                        post("/api/v1/assistant/runs")
                                .header("Authorization", "Bearer admin-token")
                                .header("Accept", MediaType.TEXT_EVENT_STREAM_VALUE)
                                .header("Idempotency-Key", "forbidden-key")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"contextType\":\"INCIDENT\",\"contextId\":\""
                                                + INCIDENT_ID
                                                + "\",\"mode\":\"DRAFT_TASKS\"}"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    private static AssistantRunResponse sampleCompletedRun(String summary) {
        return new AssistantRunResponse(
                RUN_ID,
                ADMIN_ID,
                null,
                "INCIDENT",
                INCIDENT_ID,
                EAST_ID,
                "DRAFT_TASKS",
                "COMPLETED",
                summary,
                List.of(),
                List.of(
                        new AssistantVerifiedMaterialVO(
                                "INCIDENT_SUMMARY", INCIDENT_ID.toString(), "东门积水", "积水漫过脚踝")),
                List.of(
                        new AssistantToolCallVO(
                                1,
                                "get_incident_summary",
                                Map.of("incidentId", INCIDENT_ID.toString()),
                                "SUCCEEDED",
                                Map.of("reportCount", 2),
                                null,
                                null,
                                "2026-12-05T09:00:01Z")),
                List.of(DRAFT_ID),
                "deterministic-assistant-v1",
                "assistant-s06-v1",
                new AssistantUsageVO(180, 96),
                null,
                null,
                null,
                "2026-12-05T09:00:00Z",
                "2026-12-05T09:00:02Z");
    }
}
