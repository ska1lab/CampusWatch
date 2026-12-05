package com.campuswatch.module.knowledge;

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
import com.campuswatch.module.knowledge.controller.KnowledgeQaController;
import com.campuswatch.module.knowledge.controller.vo.QaAnswerResponse;
import com.campuswatch.module.knowledge.controller.vo.QaCitationVO;
import com.campuswatch.module.knowledge.controller.vo.QaClaimVO;
import com.campuswatch.module.knowledge.controller.vo.QaResolutionVO;
import com.campuswatch.module.knowledge.controller.vo.QaUsageVO;
import com.campuswatch.module.knowledge.service.QaAnswerService;
import com.campuswatch.module.knowledge.service.QaAnswerService.CreateQaAnswerResult;
import com.campuswatch.module.knowledge.service.QaAnswerService.CreateQaResolutionResult;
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

@WebMvcTest(KnowledgeQaController.class)
@Import(WebFrameworkAutoConfiguration.class)
class KnowledgeQaControllerTest {

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final UUID ADMIN_ID = UUID.fromString("22222222-2222-4222-8222-000000000002");
    private static final UUID ANSWER_ID = UUID.fromString("99999999-9999-4999-8999-000000000001");
    private static final UUID CITATION_ID = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000001");
    private static final UUID CLAUSE_VER_ID = UUID.fromString("66666666-6666-4666-8666-000000000001");
    private static final Instant NOW = Instant.parse("2026-12-05T08:15:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SessionAuthenticator sessionAuthenticator;

    @MockitoBean
    private QaAnswerService qaAnswerService;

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
                        NOW.plusSeconds(3600));
        when(sessionAuthenticator.authenticate("admin-token")).thenReturn(Optional.of(actor));
    }

    @Test
    void streamsUtf8SseDeltaAndSingleDoneFrameWithLocationHeader() throws Exception {
        mockAdmin();
        QaAnswerResponse answer = sampleAnsweredResponse("暴雨预警颜色仅用于提示，不能直接替代事件风险等级。");
        when(qaAnswerService.createAnswer(any(), any(), eq("sse-key-1"), any()))
                .thenReturn(new CreateQaAnswerResult(answer, false));
        when(qaAnswerService.sseChunkChars()).thenReturn(8);

        MvcResult mvcResult =
                mockMvc.perform(
                                post("/api/v1/knowledge/answers")
                                        .header("Authorization", "Bearer admin-token")
                                        .header("Accept", MediaType.TEXT_EVENT_STREAM_VALUE)
                                        .header("Idempotency-Key", "sse-key-1")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"question\":\"暴雨预警颜色能直接当定级吗？\",\"campusId\":\""
                                                        + EAST_ID
                                                        + "\"}"))
                        .andExpect(status().isOk())
                        .andExpect(header().string("Location", "/api/v1/knowledge/answers/" + ANSWER_ID))
                        .andExpect(header().string("Cache-Control", "no-cache"))
                        .andExpect(content().contentType("text/event-stream;charset=utf-8"))
                        .andReturn();

        String body = mvcResult.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body).contains("event: delta\n");
        assertThat(body).contains("event: done\n");
        assertThat(body).doesNotContain("event: error\n");
        assertThat(body).contains("\"status\":\"ANSWERED\"");
        assertThat(body).contains("\"promptTokens\":120");
        assertThat(body).contains("暴雨预警颜色仅用");
    }

    @Test
    void emitsSingleErrorTerminalFrameWhenAnswerFailedWithLlmTimeout() throws Exception {
        mockAdmin();
        QaAnswerResponse failed =
                new QaAnswerResponse(
                        ANSWER_ID,
                        ADMIN_ID,
                        null,
                        "GENERAL",
                        null,
                        EAST_ID,
                        List.of(EAST_ID),
                        "暴雨处置",
                        Map.of(),
                        NOW,
                        "FAILED",
                        "",
                        List.of(),
                        List.of(),
                        List.of(),
                        null,
                        List.of(),
                        List.of(),
                        "openai-gpt",
                        "qa-grounded-v1",
                        new QaUsageVO(40, 0),
                        ErrorCode.LLM_TIMEOUT,
                        "模型生成响应超时",
                        NOW);
        when(qaAnswerService.createAnswer(any(), any(), any(), any()))
                .thenReturn(new CreateQaAnswerResult(failed, false));

        MvcResult mvcResult =
                mockMvc.perform(
                                post("/api/v1/knowledge/answers")
                                        .header("Authorization", "Bearer admin-token")
                                        .header("Accept", MediaType.TEXT_EVENT_STREAM_VALUE)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"question\":\"暴雨处置\"}"))
                        .andExpect(status().isOk())
                        .andExpect(header().string("Location", "/api/v1/knowledge/answers/" + ANSWER_ID))
                        .andReturn();

        String body = mvcResult.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body).contains("event: error\n");
        assertThat(body).contains("\"code\":\"LLM_TIMEOUT\"");
        assertThat(body).doesNotContain("event: done\n");
    }

    @Test
    void returnsJsonErrorEnvelopeForPreStreamValidationOrAuthErrorEvenWhenAcceptIsSse()
            throws Exception {
        mockAdmin();
        when(qaAnswerService.createAnswer(any(), any(), any(), any()))
                .thenThrow(BizException.forbidden("当前管理员未获该校区的管理授权"));

        mockMvc.perform(
                        post("/api/v1/knowledge/answers")
                                .header("Authorization", "Bearer admin-token")
                                .header("Accept", MediaType.TEXT_EVENT_STREAM_VALUE)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"question\":\"西校区积水处置\"}"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void supportsJsonFallbackModeGetAnswerAndAdminConflictResolution() throws Exception {
        mockAdmin();
        QaAnswerResponse answer = sampleAnsweredResponse("按东校区预案执行警戒与抽排。");
        when(qaAnswerService.createAnswer(any(), any(), eq("json-key-1"), any()))
                .thenReturn(new CreateQaAnswerResult(answer, false));
        when(qaAnswerService.getAnswer(any(), eq(ANSWER_ID))).thenReturn(answer);

        mockMvc.perform(
                        post("/api/v1/knowledge/answers")
                                .header("Authorization", "Bearer admin-token")
                                .header("Accept", MediaType.APPLICATION_JSON_VALUE)
                                .header("Idempotency-Key", "json-key-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"question\":\"东校区积水处置\",\"campusId\":\"" + EAST_ID + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/knowledge/answers/" + ANSWER_ID))
                .andExpect(jsonPath("$.status").value("ANSWERED"))
                .andExpect(jsonPath("$.citations[0].clauseVersionId").value(CLAUSE_VER_ID.toString()));

        mockMvc.perform(
                        get("/api/v1/knowledge/answers/{id}", ANSWER_ID)
                                .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answerId").value(ANSWER_ID.toString()))
                .andExpect(jsonPath("$.citations[0].edition").value("2026.1"));

        UUID resolutionId = UUID.randomUUID();
        when(qaAnswerService.createResolution(any(), eq(ANSWER_ID), any(), eq("res-key-1"), any()))
                .thenReturn(
                        new CreateQaResolutionResult(
                                new QaResolutionVO(
                                        resolutionId,
                                        ANSWER_ID,
                                        ADMIN_ID,
                                        "李华",
                                        List.of(CLAUSE_VER_ID),
                                        "按实验室补充条款执行",
                                        NOW),
                                false));

        mockMvc.perform(
                        post("/api/v1/knowledge/answers/{id}/resolutions", ANSWER_ID)
                                .header("Authorization", "Bearer admin-token")
                                .header("Idempotency-Key", "res-key-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"adoptedClauseVersionIds\":[\""
                                                + CLAUSE_VER_ID
                                                + "\"],\"reason\":\"按实验室补充条款执行\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resolutionId").value(resolutionId.toString()))
                .andExpect(jsonPath("$.adminDisplayName").value("李华"));
    }

    private static QaAnswerResponse sampleAnsweredResponse(String text) {
        return new QaAnswerResponse(
                ANSWER_ID,
                ADMIN_ID,
                null,
                "GENERAL",
                null,
                EAST_ID,
                List.of(EAST_ID),
                "暴雨积水怎么处置？",
                Map.of(),
                NOW,
                "ANSWERED",
                text,
                List.of(new QaClaimVO(1, text, true, "SUPPORTED", List.of(CITATION_ID))),
                List.of(
                        new QaCitationVO(
                                CITATION_ID,
                                1,
                                UUID.randomUUID(),
                                CLAUSE_VER_ID,
                                UUID.randomUUID(),
                                "ART-1",
                                UUID.randomUUID(),
                                "2026.1",
                                UUID.randomUUID(),
                                "FLOOD-EAST-PLAN",
                                "东校区暴雨防汛应急预案",
                                "校园安全保卫处",
                                "第1章 > 第1条",
                                "第1条 预警颜色与事件定级分离",
                                "0..30",
                                0,
                                30,
                                text,
                                0.91,
                                null)),
                List.of(),
                null,
                List.of(),
                List.of(),
                "deterministic-grounded-qa-v1",
                "qa-grounded-v1",
                new QaUsageVO(120, 48),
                null,
                null,
                NOW);
    }
}
