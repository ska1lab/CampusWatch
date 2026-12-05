package com.campuswatch.server.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.module.identity.service.CampusSnapshot;
import com.campuswatch.module.knowledge.config.KnowledgeProperties;
import com.campuswatch.module.knowledge.service.QaAnswerStatus;
import com.campuswatch.module.knowledge.service.QaGenerationException;
import com.campuswatch.module.knowledge.service.QaSynthesisPort.QaSynthesisInput;
import com.campuswatch.module.knowledge.service.QaSynthesisPort.QaSynthesisOutput;
import com.campuswatch.module.knowledge.service.QaSynthesisPort.RetrievedClauseCandidate;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import tools.jackson.databind.ObjectMapper;

class SpringAiQaSynthesisAdapterTest {

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");

    @Test
    void parsesStructuredJsonOutputAndUsageFromMockChatModel() {
        ChatModel chatModel = mock(ChatModel.class);
        UUID chunkId = UUID.randomUUID();
        UUID clauseVerId = UUID.randomUUID();

        String json =
                """
                ```json
                {
                  "status": "ANSWERED",
                  "answerText": "暴雨预警颜色不能直接替代校园事件风险等级。",
                  "claims": [
                    {
                      "claimNo": 1,
                      "statement": "暴雨预警颜色不能直接替代校园事件风险等级。",
                      "supported": true,
                      "evidenceStatus": "SUPPORTED",
                      "citations": [
                        {
                          "chunkId": "%s",
                          "clauseVersionId": "%s",
                          "startOffset": 0,
                          "endOffset": 24,
                          "quotedText": "预警颜色仅用于前期风险提示，不能直接替代风险等级。",
                          "conflictSide": null
                        }
                      ]
                    }
                  ],
                  "missingFacts": [],
                  "conflictSummary": null,
                  "conflictGroups": []
                }
                ```
                """
                        .formatted(chunkId, clauseVerId);

        ChatResponseMetadata metadata =
                ChatResponseMetadata.builder()
                        .model("gpt-4o-mini")
                        .usage(new DefaultUsage(150, 64))
                        .build();
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(json))), metadata));

        SpringAiQaSynthesisAdapter adapter =
                new SpringAiQaSynthesisAdapter(chatModel, new ObjectMapper(), new KnowledgeProperties());

        RetrievedClauseCandidate candidate =
                new RetrievedClauseCandidate(
                        chunkId,
                        clauseVerId,
                        UUID.randomUUID(),
                        "ART-1",
                        UUID.randomUUID(),
                        "2026.1",
                        UUID.randomUUID(),
                        "FLOOD-EAST-PLAN",
                        "东校区暴雨防汛应急预案",
                        "校园安全保卫处",
                        "第1章 > 第1条",
                        "第1条 预警颜色与定级分离",
                        "预警颜色仅用于前期风险提示，不能直接替代风险等级。",
                        0,
                        24,
                        0.9);

        QaSynthesisOutput output =
                adapter.synthesize(
                        new QaSynthesisInput(
                                "暴雨预警颜色能当事件定级吗？",
                                Map.of(),
                                List.of(candidate),
                                List.of(new CampusSnapshot(EAST_ID, "EAST", "东校区", "Asia/Shanghai", 1L)),
                                true));

        assertThat(output.status()).isEqualTo(QaAnswerStatus.ANSWERED);
        assertThat(output.modelName()).isEqualTo("gpt-4o-mini");
        assertThat(output.promptTokens()).isEqualTo(150);
        assertThat(output.completionTokens()).isEqualTo(64);
        assertThat(output.claims()).hasSize(1);
        assertThat(output.claims().get(0).citations().get(0).clauseVersionId())
                .isEqualTo(clauseVerId);
    }

    @Test
    void mapsTimeoutAndMalformedJsonToTypedQaGenerationExceptions() {
        ChatModel chatModel = mock(ChatModel.class);
        SpringAiQaSynthesisAdapter adapter =
                new SpringAiQaSynthesisAdapter(chatModel, new ObjectMapper(), new KnowledgeProperties());
        QaSynthesisInput input =
                new QaSynthesisInput("暴雨积水处置", Map.of(), List.of(), List.of(), false);

        when(chatModel.call(any(Prompt.class)))
                .thenThrow(new RuntimeException("Read timed out", new SocketTimeoutException("timeout")));
        assertThatThrownBy(() -> adapter.synthesize(input))
                .isInstanceOf(QaGenerationException.class)
                .satisfies(
                        ex ->
                                assertThat(((QaGenerationException) ex).getErrorCode())
                                        .isEqualTo(ErrorCode.LLM_TIMEOUT));

        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("not-json")))));
        assertThatThrownBy(() -> adapter.synthesize(input))
                .isInstanceOf(QaGenerationException.class)
                .satisfies(
                        ex ->
                                assertThat(((QaGenerationException) ex).getErrorCode())
                                        .isEqualTo(ErrorCode.LLM_PROVIDER_ERROR));
    }
}
