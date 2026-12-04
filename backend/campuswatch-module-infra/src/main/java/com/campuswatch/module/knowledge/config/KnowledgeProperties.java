package com.campuswatch.module.knowledge.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "campuswatch.knowledge")
public class KnowledgeProperties {

    private String embeddingMode = "deterministic";
    private int embeddingDimensions = 1536;
    private int maxChunkChars = 500;
    private int chunkOverlapChars = 60;

    public String getEmbeddingMode() {
        return embeddingMode;
    }

    public void setEmbeddingMode(String embeddingMode) {
        this.embeddingMode = embeddingMode;
    }

    public int getEmbeddingDimensions() {
        return embeddingDimensions;
    }

    public void setEmbeddingDimensions(int embeddingDimensions) {
        this.embeddingDimensions = embeddingDimensions;
    }

    public int getMaxChunkChars() {
        return maxChunkChars;
    }

    public void setMaxChunkChars(int maxChunkChars) {
        this.maxChunkChars = maxChunkChars;
    }

    public int getChunkOverlapChars() {
        return chunkOverlapChars;
    }

    public void setChunkOverlapChars(int chunkOverlapChars) {
        this.chunkOverlapChars = chunkOverlapChars;
    }
}
