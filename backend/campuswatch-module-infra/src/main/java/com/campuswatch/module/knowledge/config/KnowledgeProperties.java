package com.campuswatch.module.knowledge.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "campuswatch.knowledge")
public class KnowledgeProperties {

    private String embeddingMode = "deterministic";
    private int embeddingDimensions = 1536;
    private int maxChunkChars = 500;
    private int chunkOverlapChars = 60;
    private String qaMode = "deterministic";
    private String qaModelName = "deterministic-grounded-qa-v1";
    private String qaPromptVersion = "qa-grounded-v1";
    private double qaMinScore = 0.12;
    private int qaSseChunkChars = 24;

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

    public String getQaMode() {
        return qaMode;
    }

    public void setQaMode(String qaMode) {
        this.qaMode = qaMode;
    }

    public String getQaModelName() {
        return qaModelName;
    }

    public void setQaModelName(String qaModelName) {
        this.qaModelName = qaModelName;
    }

    public String getQaPromptVersion() {
        return qaPromptVersion;
    }

    public void setQaPromptVersion(String qaPromptVersion) {
        this.qaPromptVersion = qaPromptVersion;
    }

    public double getQaMinScore() {
        return qaMinScore;
    }

    public void setQaMinScore(double qaMinScore) {
        this.qaMinScore = qaMinScore;
    }

    public int getQaSseChunkChars() {
        return qaSseChunkChars;
    }

    public void setQaSseChunkChars(int qaSseChunkChars) {
        this.qaSseChunkChars = qaSseChunkChars;
    }
}
