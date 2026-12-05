package com.campuswatch.server.assistance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.module.assistance.config.AssistantProperties;
import com.campuswatch.module.assistance.service.AssistantExecutionException;
import com.campuswatch.module.assistance.service.AssistantOrchestrationPort.SynthesisInput;
import com.campuswatch.module.assistance.service.AssistantOrchestrationPort.SynthesisOutput;
import com.campuswatch.module.assistance.service.AssistantRunMode;
import com.campuswatch.module.assistance.service.AssistantRunStatus;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import tools.jackson.databind.ObjectMapper;

class SpringAiAssistantAdapterTest {

    @Test
    void parsesCodeFencedTaskDraftJsonAndCitations() {
        ChatModel chatModel = mock(ChatModel.class);
        UUID assignee1 = UUID.fromString("22222222-2222-4222-8222-000000000007");
        UUID clauseVerId = UUID.fromString("66666666-6666-4666-8666-000000000002");
        String json =
                """
                ```json
                {
                  "status": "COMPLETED",
                  "summaryText": "已拟定 1 项警戒线任务草案（未正式派发）。",
                  "missingFacts": [],
                  "noticeDraftPayload": null,
                  "taskDispatchPayload": {
                    "note": "暴雨应急封控",
                    "items": [
                      {
                        "itemId": "item-1",
                        "mode": "NEW",
                        "title": "东门通道警戒封控",
                        "requirementDescription": "完成东门地下通道封控与绕行引导",
                        "required": true,
                        "assigneeId": "%s",
                        "acceptanceCriteria": "现场拉设警戒线并回传照片"
                      }
                    ]
                  },
                  "draftCitations": [
                    {
                      "clauseVersionId": "%s",
                      "isCritical": true,
                      "supportedStatement": "依据防汛预案第2条执行警戒封控"
                    }
                  ]
                }
                ```
                """
                        .formatted(assignee1, clauseVerId);
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(json)))));

        SpringAiAssistantAdapter adapter =
                new SpringAiAssistantAdapter(
                        chatModel, new ObjectMapper(), new AssistantProperties());

        SynthesisOutput output =
                adapter.synthesize(
                        new SynthesisInput(
                                AssistantRunMode.DRAFT_TASKS,
                                "拟定防汛任务",
                                Map.of(),
                                null,
                                null,
                                List.of(),
                                List.of()));

        assertThat(output.status()).isEqualTo(AssistantRunStatus.COMPLETED);
        assertThat(output.taskDispatchPayload()).isNotNull();
        assertThat(output.taskDispatchPayload().items()).hasSize(1);
        assertThat(output.taskDispatchPayload().items().get(0).assigneeId()).isEqualTo(assignee1);
        assertThat(output.draftCitations()).hasSize(1);
        assertThat(output.draftCitations().get(0).clauseVersionId()).isEqualTo(clauseVerId);
    }

    @Test
    void mapsSocketTimeoutToLlmTimeoutException() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class)))
                .thenThrow(new RuntimeException("Read timed out", new SocketTimeoutException("timeout")));

        SpringAiAssistantAdapter adapter =
                new SpringAiAssistantAdapter(
                        chatModel, new ObjectMapper(), new AssistantProperties());

        assertThatThrownBy(
                        () ->
                                adapter.synthesize(
                                        new SynthesisInput(
                                                AssistantRunMode.INCIDENT_TRIAGE,
                                                "整理现场",
                                                Map.of(),
                                                null,
                                                null,
                                                List.of(),
                                                List.of())))
                .isInstanceOf(AssistantExecutionException.class)
                .satisfies(
                        ex -> {
                            AssistantExecutionException aex = (AssistantExecutionException) ex;
                            assertThat(aex.getErrorCode()).isEqualTo(ErrorCode.LLM_TIMEOUT);
                            assertThat(aex.getFailureStep()).isEqualTo("synthesize_output");
                        });
    }
}
