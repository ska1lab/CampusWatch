package com.campuswatch.server.knowledge;

import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.module.knowledge.config.KnowledgeProperties;
import com.campuswatch.module.knowledge.controller.vo.QaConflictGroupVO;
import com.campuswatch.module.knowledge.controller.vo.QaMissingFactVO;
import com.campuswatch.module.knowledge.service.QaAnswerStatus;
import com.campuswatch.module.knowledge.service.QaGenerationException;
import com.campuswatch.module.knowledge.service.QaPromptTemplate;
import com.campuswatch.module.knowledge.service.QaSynthesisPort;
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
 * Spring AI OpenAI {@link ChatModel} adapter for grounded QA, enabled explicitly via
 * {@code campuswatch.knowledge.qa-mode=openai} (e.g. local {@code @Tag("llm-eval")} runs or live
 * deployment).
 */
@Component
@ConditionalOnProperty(
        prefix = "campuswatch.knowledge",
        name = "qa-mode",
        havingValue = "openai")
public class SpringAiQaSynthesisAdapter implements QaSynthesisPort {

    private final ChatModel chatModel;
    private final ObjectMapper objectMapper;
    private final KnowledgeProperties properties;

    public SpringAiQaSynthesisAdapter(
            ChatModel chatModel, ObjectMapper objectMapper, KnowledgeProperties properties) {
        this.chatModel = chatModel;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    @Override
    public QaSynthesisOutput synthesize(QaSynthesisInput input) {
        Prompt prompt =
                new Prompt(
                        List.of(
                                new SystemMessage(QaPromptTemplate.systemPrompt()),
                                new UserMessage(QaPromptTemplate.userPrompt(input))));
        ChatResponse response;
        try {
            response = chatModel.call(prompt);
        } catch (RuntimeException ex) {
            if (isTimeout(ex)) {
                throw new QaGenerationException(
                        ErrorCode.LLM_TIMEOUT, "模型生成响应超时，请稍后重试或人工查阅原条款", ex);
            }
            throw new QaGenerationException(
                    ErrorCode.LLM_PROVIDER_ERROR, "模型生成调用失败：" + ex.getMessage(), ex);
        }

        String rawContent =
                response == null || response.getResult() == null || response.getResult().getOutput() == null
                        ? null
                        : response.getResult().getOutput().getText();
        if (rawContent == null || rawContent.isBlank()) {
            throw new QaGenerationException(ErrorCode.LLM_PROVIDER_ERROR, "模型返回空内容");
        }

        int promptTokens = 0;
        int completionTokens = 0;
        String modelName = properties.getQaModelName();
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

        return parseStructuredOutput(rawContent, modelName, promptTokens, completionTokens);
    }

    private QaSynthesisOutput parseStructuredOutput(
            String rawContent, String modelName, int promptTokens, int completionTokens) {
        String cleaned = stripCodeFence(rawContent.trim());
        JsonNode root;
        try {
            root = objectMapper.readTree(cleaned);
        } catch (Exception ex) {
            throw new QaGenerationException(
                    ErrorCode.LLM_PROVIDER_ERROR, "模型输出非合法 JSON 结构", ex);
        }

        QaAnswerStatus status = parseStatus(root.path("status").asText(""));
        String answerText = root.path("answerText").asText("").trim();
        String conflictSummary =
                root.path("conflictSummary").isMissingNode() || root.path("conflictSummary").isNull()
                        ? null
                        : root.path("conflictSummary").asText(null);

        List<SynthesizedClaim> claims = new ArrayList<>();
        JsonNode claimsNode = root.path("claims");
        if (claimsNode.isArray()) {
            int fallbackNo = 1;
            for (JsonNode claimNode : claimsNode) {
                int claimNo = claimNode.path("claimNo").asInt(fallbackNo);
                fallbackNo = Math.max(fallbackNo + 1, claimNo + 1);
                String statement = claimNode.path("statement").asText("").trim();
                boolean supported = claimNode.path("supported").asBoolean(true);
                String evidenceStatus =
                        claimNode.path("evidenceStatus").asText(supported ? "SUPPORTED" : "UNSUPPORTED");
                List<SynthesizedCitation> citations = new ArrayList<>();
                JsonNode citNodes = claimNode.path("citations");
                if (citNodes.isArray()) {
                    for (JsonNode cn : citNodes) {
                        UUID chunkId = parseUuidOrNull(cn.path("chunkId").asText(null));
                        UUID clauseVersionId =
                                parseUuidOrNull(cn.path("clauseVersionId").asText(null));
                        if (chunkId != null && clauseVersionId != null) {
                            int startOffset = Math.max(0, cn.path("startOffset").asInt(0));
                            int endOffset = Math.max(startOffset + 1, cn.path("endOffset").asInt(1));
                            String quotedText = cn.path("quotedText").asText("");
                            String conflictSide =
                                    cn.path("conflictSide").isNull() || cn.path("conflictSide").isMissingNode()
                                            ? null
                                            : cn.path("conflictSide").asText(null);
                            citations.add(
                                    new SynthesizedCitation(
                                            chunkId,
                                            clauseVersionId,
                                            startOffset,
                                            endOffset,
                                            quotedText,
                                            conflictSide));
                        }
                    }
                }
                if (!statement.isEmpty()) {
                    claims.add(
                            new SynthesizedClaim(
                                    claimNo, statement, supported, evidenceStatus, citations));
                }
            }
        }

        List<QaMissingFactVO> missingFacts = new ArrayList<>();
        JsonNode missingNode = root.path("missingFacts");
        if (missingNode.isArray()) {
            for (JsonNode mn : missingNode) {
                String field = mn.path("field").asText("").trim();
                String label = mn.path("label").asText("").trim();
                String promptText = mn.path("prompt").asText("").trim();
                boolean required = mn.path("required").asBoolean(true);
                if (!field.isEmpty() && !promptText.isEmpty()) {
                    missingFacts.add(
                            new QaMissingFactVO(
                                    field, label.isEmpty() ? field : label, promptText, required));
                }
            }
        }

        List<QaConflictGroupVO> conflictGroups = new ArrayList<>();
        JsonNode cgNode = root.path("conflictGroups");
        if (cgNode.isArray()) {
            for (JsonNode gn : cgNode) {
                String topic = gn.path("topic").asText("").trim();
                String sideALabel = gn.path("sideALabel").asText("").trim();
                String sideBLabel = gn.path("sideBLabel").asText("").trim();
                List<UUID> cvIds = new ArrayList<>();
                JsonNode idsNode = gn.path("clauseVersionIds");
                if (idsNode.isArray()) {
                    for (JsonNode idNode : idsNode) {
                        UUID id = parseUuidOrNull(idNode.asText(null));
                        if (id != null) {
                            cvIds.add(id);
                        }
                    }
                }
                if (!topic.isEmpty()) {
                    conflictGroups.add(new QaConflictGroupVO(topic, sideALabel, sideBLabel, cvIds));
                }
            }
        }

        return new QaSynthesisOutput(
                status,
                answerText,
                claims,
                missingFacts,
                conflictSummary,
                conflictGroups,
                modelName,
                QaPromptTemplate.PROMPT_VERSION,
                promptTokens,
                completionTokens);
    }

    private static QaAnswerStatus parseStatus(String raw) {
        return switch (raw.toUpperCase(Locale.ROOT)) {
            case "ANSWERED" -> QaAnswerStatus.ANSWERED;
            case "NEEDS_CLARIFICATION" -> QaAnswerStatus.NEEDS_CLARIFICATION;
            case "INSUFFICIENT_EVIDENCE" -> QaAnswerStatus.INSUFFICIENT_EVIDENCE;
            case "CONFLICT" -> QaAnswerStatus.CONFLICT;
            default -> QaAnswerStatus.INSUFFICIENT_EVIDENCE;
        };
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
