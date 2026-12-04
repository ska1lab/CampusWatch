package com.campuswatch.module.knowledge.service;

import java.util.List;

/**
 * Embedding boundary decoupling knowledge indexing and search from external LLM APIs.
 */
public interface KnowledgeEmbeddingPort {

    int dimensions();

    float[] embed(String text);

    default List<float[]> embedAll(List<String> texts) {
        return texts.stream().map(this::embed).toList();
    }
}
