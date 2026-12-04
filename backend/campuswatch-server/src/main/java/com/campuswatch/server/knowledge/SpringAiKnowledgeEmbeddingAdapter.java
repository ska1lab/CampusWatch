package com.campuswatch.server.knowledge;

import com.campuswatch.module.knowledge.config.KnowledgeProperties;
import com.campuswatch.module.knowledge.service.KnowledgeEmbeddingPort;
import java.util.List;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Spring AI OpenAI EmbeddingModel adapter enabled explicitly via
 * {@code campuswatch.knowledge.embedding-mode=openai} (e.g. local llm-eval or live deployment).
 */
@Component
@ConditionalOnProperty(
        prefix = "campuswatch.knowledge",
        name = "embedding-mode",
        havingValue = "openai")
public class SpringAiKnowledgeEmbeddingAdapter implements KnowledgeEmbeddingPort {

    private final EmbeddingModel embeddingModel;
    private final int dimensions;

    public SpringAiKnowledgeEmbeddingAdapter(
            EmbeddingModel embeddingModel, KnowledgeProperties properties) {
        this.embeddingModel = embeddingModel;
        this.dimensions = properties.getEmbeddingDimensions();
    }

    @Override
    public int dimensions() {
        return dimensions;
    }

    @Override
    public float[] embed(String text) {
        return embeddingModel.embed(text);
    }

    @Override
    public List<float[]> embedAll(List<String> texts) {
        return embeddingModel.embed(texts);
    }
}
