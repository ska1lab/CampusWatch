package com.campuswatch.server.assistance;

import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.module.assistance.config.AssistantProperties;
import com.campuswatch.module.assistance.controller.vo.AssistantMissingFactVO;
import com.campuswatch.module.assistance.service.AssistantExecutionException;
import com.campuswatch.module.assistance.service.AssistantOrchestrationPort;
import com.campuswatch.module.assistance.service.AssistantPromptTemplate;
import com.campuswatch.module.assistance.service.AssistantRunMode;
import com.campuswatch.module.assistance.service.AssistantRunStatus;
import com.campuswatch.module.confirmation.controller.vo.DraftCitationInputVO;
import com.campuswatch.module.confirmation.controller.vo.NoticeDraftPayloadVO;
import com.campuswatch.module.confirmation.controller.vo.TaskDispatchDraftPayloadVO;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Spring AI OpenAI {@link ChatModel} adapter for read-only agent orchestration, enabled explicitly
 * via {@code campuswatch.assistant.mode=openai} (e.g. local {@code @Tag("llm-eval")} runs).
 */
@Component
@ConditionalOnProperty(
        prefix = "campuswatch.assistant",
        name = "mode",
        havingValue = "openai")
public class SpringAiAssistantAdapter implements AssistantOrchestrationPort {

    private static final String STEP_SYNTHESIZE = "synthesize_output";

    private final ChatModel chatModel;
    private final ObjectMapper objectMapper;
    private final AssistantProperties properties;

    public SpringAiAssistantAdapter(
            ChatModel chatModel, ObjectMapper objectMapper, AssistantProperties properties) {
        this.chatModel = chatModel;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    @Override
    public SynthesisOutput synthesize(SynthesisInput input) {
        Prompt prompt =
                new Prompt(
                        List.of(
                                new SystemMessage(AssistantPromptTemplate.systemPrompt()),
                                new UserMessage(AssistantPromptTemplate.userPrompt(input))));
        ChatResponse response;
        try {
            response = chatModel.call(prompt);
        } catch (RuntimeException ex) {
            if (isTimeout(ex)) {
                throw new AssistantExecutionException(
                        STEP_SYNTHESIZE,
                        ErrorCode.LLM_TIMEOUT,
                        "智能体模型生成响应超时，请稍后重试或用已核实材料手工拟稿",
                        ex);
            }
            throw new AssistantExecutionException(
                    STEP_SYNTHESIZE,
                    ErrorCode.LLM_PROVIDER_ERROR,
                    "智能体模型调用失败：" + ex.getMessage(),
                    ex);
        }

        String rawContent =
                response == null
                                || response.getResult() == null
                                || response.getResult().getOutput() == null
                        ? null
                        : response.getResult().getOutput().getText();
        if (rawContent == null || rawContent.isBlank()) {
            throw new AssistantExecutionException(
                    STEP_SYNTHESIZE, ErrorCode.LLM_PROVIDER_ERROR, "智能体模型返回空内容");
        }

        int promptTokens = 0;
        int completionTokens = 0;
        String modelName = properties.getModelName();
        if (response.getMetadata() != null) {
            if (response.getMetadata().getModel() != null
                    && !response.getMetadata().getModel().isBlank()) {
                modelName = response.getMetadata().getModel();
            }
            Usage usage = response.getMetadata().getUsage();
            if (usage != null) {
                promptTokens = usage.getPromptTokens() == null ? 0 : usage.getPromptTokens();
                completionTokens =
                        usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens();
            }
        }

        return parseStructuredOutput(
                input.mode(), rawContent, modelName, promptTokens, completionTokens);
    }

    private SynthesisOutput parseStructuredOutput(
            AssistantRunMode mode,
            String rawContent,
            String modelName,
            int promptTokens,
            int completionTokens) {
        String cleaned = stripCodeFence(rawContent.trim());
        JsonNode root;
        try {
            root = objectMapper.readTree(cleaned);
        } catch (Exception ex) {
            throw new AssistantExecutionException(
                    STEP_SYNTHESIZE, ErrorCode.LLM_PROVIDER_ERROR, "智能体输出非合法 JSON 结构", ex);
        }

        AssistantRunStatus status =
                "NEEDS_CLARIFICATION".equalsIgnoreCase(root.path("status").asText(""))
                        ? AssistantRunStatus.NEEDS_CLARIFICATION
                        : AssistantRunStatus.COMPLETED;
        String summaryText = root.path("summaryText").asText("").trim();
        if (summaryText.isEmpty()) {
            summaryText = "智能体已完成整理。";
        }

        List<AssistantMissingFactVO> missingFacts = new ArrayList<>();
        JsonNode missingNode = root.path("missingFacts");
        if (missingNode.isArray()) {
            for (JsonNode mn : missingNode) {
                String field = mn.path("field").asText("").trim();
                String label = mn.path("label").asText("").trim();
                String promptText = mn.path("prompt").asText("").trim();
                boolean required = mn.path("required").asBoolean(true);
                if (!field.isEmpty() && !promptText.isEmpty()) {
                    missingFacts.add(
                            new AssistantMissingFactVO(
                                    field, label.isEmpty() ? field : label, promptText, required));
                }
            }
        }

        NoticeDraftPayloadVO noticePayload = null;
        TaskDispatchDraftPayloadVO taskPayload = null;
        try {
            if (mode == AssistantRunMode.DRAFT_NOTICE
                    && root.hasNonNull("noticeDraftPayload")
                    && root.path("noticeDraftPayload").isObject()) {
                noticePayload =
                        objectMapper.treeToValue(
                                root.path("noticeDraftPayload"), NoticeDraftPayloadVO.class);
            }
            if (mode == AssistantRunMode.DRAFT_TASKS
                    && root.hasNonNull("taskDispatchPayload")
                    && root.path("taskDispatchPayload").isObject()) {
                taskPayload =
                        objectMapper.treeToValue(
                                root.path("taskDispatchPayload"), TaskDispatchDraftPayloadVO.class);
            }
        } catch (Exception ex) {
            throw new AssistantExecutionException(
                    STEP_SYNTHESIZE, ErrorCode.LLM_PROVIDER_ERROR, "智能体草案字段格式不合法", ex);
        }

        List<DraftCitationInputVO> citations = new ArrayList<>();
        JsonNode citNode = root.path("draftCitations");
        if (citNode.isArray()) {
            for (JsonNode cn : citNode) {
                UUID cvId = parseUuidOrNull(cn.path("clauseVersionId").asText(null));
                String stmt = cn.path("supportedStatement").asText("").trim();
                boolean isCritical = cn.path("isCritical").asBoolean(true);
                if (cvId != null && !stmt.isEmpty()) {
                    citations.add(new DraftCitationInputVO(cvId, isCritical, stmt));
                }
            }
        }

        return new SynthesisOutput(
                status,
                summaryText,
                List.copyOf(missingFacts),
                noticePayload,
                taskPayload,
                List.copyOf(citations),
                modelName,
                AssistantPromptTemplate.PROMPT_VERSION,
                promptTokens,
                completionTokens);
    }

    private static String stripCodeFence(String text) {
        if (text.startsWith("```")) {
            int firstNewline = text.indexOf('\n');
            if (firstNewline != -1) {
                text = text.substring(firstNewline + 1);
            }
            if (text.endsWith("```")) {
                text = text.substring(0, text.length() - 3);
            }
        }
        return text.trim();
    }

    private static UUID parseUuidOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static boolean isTimeout(Throwable ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof TimeoutException || cursor instanceof SocketTimeoutException) {
                return true;
            }
            String msg = cursor.getMessage();
            if (msg != null && msg.toLowerCase(Locale.ROOT).contains("timeout")) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }
}
